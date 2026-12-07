package ru.interview.trainer.ai;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

@Configuration
class AiWorkers {
    @Bean("interviewWorkers")
    ThreadPoolTaskExecutor interviewWorkers(AiLimits limits) {
        var pool = new ThreadPoolTaskExecutor();
        pool.setCorePoolSize(limits.workers());
        pool.setMaxPoolSize(limits.workers());
        pool.setQueueCapacity(limits.queueSize());
        pool.setThreadNamePrefix("interview-ai-");
        return pool;
    }
}
