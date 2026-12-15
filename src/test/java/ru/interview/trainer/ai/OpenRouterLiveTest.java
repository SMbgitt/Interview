package ru.interview.trainer.ai;

import java.net.URI;
import java.time.Duration;
import java.util.List;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.web.client.RestClient;
import ru.interview.trainer.assessment.OpenAnswerEvaluator;

import static org.assertj.core.api.Assertions.assertThat;

class OpenRouterLiveTest {
    @Test
    @EnabledIfEnvironmentVariable(named = "OPENROUTER_LIVE_SMOKE", matches = "1")
    void checksEachApprovedModelOnce() {
        var settings = new AiSettings(AiSettings.Mode.OPENROUTER, URI.create("https://openrouter.ai/api/v1"),
                "deepseek/deepseek-chat-v3-0324", "openai/gpt-5.4-mini", Duration.ofSeconds(45), 0, 750, 2, 1, false);
        String key = System.getenv("OPENROUTER_API_KEY");
        assertThat(key != null && !key.isBlank()).as("OPENROUTER_API_KEY is available").isTrue();
        var client = new ChatCompletionClient(RestClient.builder(), new ObjectMapper(), settings, key);
        var interview = new ModelInterviewer(client, settings).clarify(new InterviewProvider.Input(
                "Java Backend", "Транзакции", "Что означает атомарность?", "Операция целиком выполняется или откатывается.", List.of()));
        System.out.println("LIVE interview usage: " + interview.usage());
        var evaluation = new ModelEvaluator(client, settings).evaluate(new OpenAnswerEvaluator.Input(
                "Java Backend", "Junior", 1, "Что означает атомарность транзакции?",
                "Все изменения применяются вместе, либо ни одно не применяется.", "Объяснить принцип всё или ничего.",
                "Если одна часть не выполнена, отменяются все изменения транзакции.", List.of()));
        System.out.println("LIVE evaluation usage: " + evaluation.usage());
        assertThat(evaluation.value().feedback()).isNotBlank();
    }
}
