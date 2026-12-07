package ru.interview.trainer.analytics;

import org.springframework.stereotype.Component;

@Component
public class CheckLabels {
    public String label(String type) {
        return switch (type) {
            case "DIAGNOSTIC" -> "Входная диагностика";
            case "PRACTICE" -> "Тренировка";
            case "TOPIC_INTERVIEW" -> "Тематическое собеседование";
            case "MOCK" -> "Пробное собеседование";
            case "FINAL" -> "Итоговое собеседование";
            default -> type;
        };
    }
}
