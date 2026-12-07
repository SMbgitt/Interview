package ru.interview.trainer.ai;

import java.net.URI;
import java.net.http.HttpClient;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

@Component
@ConditionalOnProperty(name = "interview.ai.mode", havingValue = "OPENROUTER")
public class OpenRouterClient {
    private final RestClient http;
    private final ObjectMapper json;
    private final AiSettings settings;
    private final URI endpoint;

    public OpenRouterClient(RestClient.Builder builder, ObjectMapper json, AiSettings settings,
                            @Value("${OPENROUTER_API_KEY:}") String key) {
        if (key.isBlank()) throw new IllegalStateException("Для OPENROUTER требуется OPENROUTER_API_KEY");
        URI base = settings.baseUrl();
        if (!"https".equalsIgnoreCase(base.getScheme())
                && !("http".equalsIgnoreCase(base.getScheme()) && ("localhost".equals(base.getHost())
                || "127.0.0.1".equals(base.getHost())))) {
            throw new IllegalArgumentException("Адрес OpenRouter должен использовать HTTPS");
        }
        var factory = new JdkClientHttpRequestFactory(HttpClient.newBuilder()
                .connectTimeout(settings.timeout()).followRedirects(HttpClient.Redirect.NEVER).build());
        factory.setReadTimeout(settings.timeout());
        this.http = builder.requestFactory(factory).defaultHeader("Authorization", "Bearer " + key).build();
        this.json = json;
        this.settings = settings;
        this.endpoint = URI.create(base.toString().replaceAll("/+$", "") + "/chat/completions");
    }

    AiReply<JsonNode> complete(String model, String version, String instructions, Object input,
                               Map<String, Object> schema, Map<String, Object> options) {
        String data;
        try {
            data = json.writeValueAsString(input);
        } catch (JsonProcessingException failure) {
            throw new AiFailure("INVALID_INPUT", false);
        }
        if (data.length() > 52_000) throw new AiFailure("CONTEXT_LIMIT", false);
        Map<String, Object> request = new LinkedHashMap<>();
        request.put("model", model);
        request.put("messages", List.of(Map.of("role", "system", "content", instructions),
                Map.of("role", "user", "content", data)));
        request.put("max_tokens", settings.maxOutputTokens());
        request.put("provider", Map.of("require_parameters", true));
        if (schema != null) {
            request.put("response_format", Map.of("type", "json_schema", "json_schema",
                    Map.of("name", version.replace('-', '_'), "strict", true, "schema", schema)));
        }
        request.putAll(options);
        JsonNode response;
        try {
            response = http.post().uri(endpoint).contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                    .body(request).retrieve().body(JsonNode.class);
        } catch (RestClientResponseException failure) {
            int status = failure.getStatusCode().value();
            String code = switch (status) {
                case 401, 403 -> "AUTHORIZATION";
                case 402 -> "BALANCE";
                case 429 -> "RATE_LIMIT";
                default -> status >= 500 ? "API_UNAVAILABLE" : "API_REJECTED";
            };
            throw new AiFailure(code, status == 429 || status >= 500);
        } catch (ResourceAccessException failure) {
            // A timeout may already have incurred a charge.
            throw new AiFailure("NETWORK_OR_TIMEOUT", false);
        } catch (RestClientException failure) {
            throw new AiFailure("INVALID_RESPONSE", false);
        }
        if (response == null) throw new AiFailure("INVALID_RESPONSE", false);
        var usage = response.path("usage");
        var metrics = new AiReply.Usage(tokenCount(usage.path("prompt_tokens")),
                tokenCount(usage.path("completion_tokens")),
                usage.path("cost").isNumber() ? usage.path("cost").decimalValue() : null);
        var choice = response.path("choices").path(0);
        if (!"stop".equals(choice.path("finish_reason").asText())) {
            throw new AiFailure("length".equals(choice.path("finish_reason").asText())
                    ? "TRUNCATED" : "INVALID_RESPONSE", false, metrics);
        }
        var content = choice.path("message").path("content");
        if (!content.isTextual() || content.asText().length() > 36_000) {
            throw new AiFailure("INVALID_RESPONSE", false, metrics);
        }
        try {
            var parsed = json.reader().with(com.fasterxml.jackson.databind.DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
                    .with(com.fasterxml.jackson.databind.DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
                    .with(com.fasterxml.jackson.core.JsonParser.Feature.STRICT_DUPLICATE_DETECTION).readTree(content.asText());
            return new AiReply<>(parsed, response.path("model").asText(model), version, metrics);
        } catch (JsonProcessingException | NumberFormatException failure) {
            throw new AiFailure("INVALID_JSON", false, metrics);
        }
    }

    private static Integer tokenCount(JsonNode node) {
        return node.isIntegralNumber() && node.canConvertToInt() && node.intValue() >= 0 ? node.intValue() : null;
    }
}
