package ru.interview.trainer.ai;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.databind.JsonNode;
import ru.interview.trainer.assessment.OpenAnswerEvaluator.Evaluation;

final class AiOutput {
    private AiOutput() {}

    private static final Map<String, Object> NUMBER = Map.of("type", "number", "minimum", 0, "maximum", 100);
    private static final Map<String, Object> LIST = Map.of("type", "array", "maxItems", 5,
            "items", Map.of("type", "string", "maxLength", 300));
    static final Map<String, Object> EVALUATION = object(Map.of("correctness", NUMBER, "depth", NUMBER,
            "feedback", Map.of("type", "string", "maxLength", 800), "strengths", LIST, "mistakes", LIST,
            "missingConcepts", LIST, "recommendations", LIST));
    static final Map<String, Object> CLARIFICATION = object(Map.of("question",
            Map.of("type", List.of("string", "null"), "maxLength", 350)));

    static Evaluation evaluation(AiReply<JsonNode> reply) {
        var node = reply.value();
        if (!node.isObject() || node.size() != 7) throw invalid(reply);
        return new Evaluation(number(reply, "correctness"), number(reply, "depth"),
                text(reply, node.path("feedback"), 800), list(reply, "strengths"), list(reply, "mistakes"),
                list(reply, "missingConcepts"), list(reply, "recommendations"));
    }

    static String clarification(AiReply<JsonNode> reply) {
        var node = reply.value();
        if (!node.isObject() || node.size() != 1 || !node.has("question")) throw invalid(reply);
        return node.get("question").isNull() ? null : text(reply, node.get("question"), 350);
    }

    private static BigDecimal number(AiReply<JsonNode> reply, String key) {
        var value = reply.value().path(key);
        if (!value.isNumber()) throw invalid(reply);
        var number = value.decimalValue();
        if (number.signum() < 0 || number.compareTo(BigDecimal.valueOf(100)) > 0) throw invalid(reply);
        return number;
    }

    private static List<String> list(AiReply<JsonNode> reply, String key) {
        var values = reply.value().path(key);
        if (!values.isArray() || values.size() > 5) throw invalid(reply);
        var result = new ArrayList<String>();
        values.forEach(value -> result.add(text(reply, value, 300)));
        return List.copyOf(result);
    }

    private static String text(AiReply<JsonNode> reply, JsonNode node, int limit) {
        if (!node.isTextual() || node.asText().isBlank() || node.asText().length() > limit) throw invalid(reply);
        return node.asText().strip();
    }

    private static AiFailure invalid(AiReply<?> reply) {
        return new AiFailure("INVALID_SCHEMA", false, reply.usage());
    }

    private static Map<String, Object> object(Map<String, Object> properties) {
        return Map.of("type", "object", "additionalProperties", false,
                "required", List.copyOf(properties.keySet()), "properties", properties);
    }
}
