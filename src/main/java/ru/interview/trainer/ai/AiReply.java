package ru.interview.trainer.ai;

import java.math.BigDecimal;

public record AiReply<T>(T value, String model, String promptVersion, Usage usage) {
    public record Usage(Integer inputTokens, Integer outputTokens, BigDecimal cost) {}
}
