package ru.interview.trainer.ai;

import java.math.BigDecimal;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("interview.limits")
public record AiLimits(int attemptsPerUser, int attemptsPerApp, int callsPerUser, int callsPerApp,
                       BigDecimal dailyUserUsd, BigDecimal dailyAppUsd, int recoveryCalls,
                       int workers, int queueSize) {
    public static final BigDecimal MAX_PROMPT_PER_MILLION = new BigDecimal("1");
    public static final BigDecimal MAX_COMPLETION_PER_MILLION = new BigDecimal("6");
    public static final int MAX_REQUEST_BYTES = 24_000;
    // Includes room for provider message framing and the full 4096-token output ceiling.
    public static final BigDecimal CALL_RESERVATION = new BigDecimal("0.060000");

    public AiLimits {
        if (attemptsPerUser < 1 || attemptsPerApp < 1 || callsPerUser < 1 || callsPerApp < 1
                || dailyUserUsd == null || dailyUserUsd.signum() <= 0 || dailyAppUsd == null
                || dailyAppUsd.signum() <= 0 || recoveryCalls < 0 || recoveryCalls > 10
                || workers < 1 || workers > 16 || queueSize < 1 || queueSize > 100) {
            throw new IllegalArgumentException("Проверьте значения лимитов интервью");
        }
    }
}
