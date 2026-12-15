package ru.interview.trainer.ai;

import java.net.URI;
import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("interview.ai")
public record AiSettings(Mode mode, URI baseUrl, String interviewerModel, String evaluatorModel,
                         Duration timeout, int maxRetries, int maxOutputTokens, int maxRequests,
                         int maxClarifications, boolean interviewerStructuredOutputs) {
    public enum Mode { MOCK, OPENROUTER, DEEPSEEK }

    public String activeInterviewerModel() {
        return mode == Mode.DEEPSEEK ? "deepseek-flash" : interviewerModel;
    }

    public String activeEvaluatorModel() {
        return mode == Mode.DEEPSEEK ? "deepseek-v4-pro" : evaluatorModel;
    }

    public AiSettings {
        if (mode == null || baseUrl == null || timeout == null || timeout.isNegative() || timeout.isZero()
                || timeout.compareTo(Duration.ofMinutes(2)) > 0 || maxRetries < 0 || maxRetries > 3
                || maxOutputTokens < 64 || maxOutputTokens > 4096 || maxRequests < 1 || maxRequests > 1000
                || maxClarifications < 0 || maxClarifications > 5
                || interviewerModel == null || interviewerModel.isBlank() || evaluatorModel == null || evaluatorModel.isBlank()) {
            throw new IllegalArgumentException("Проверьте конфигурацию ИИ");
        }
    }
}
