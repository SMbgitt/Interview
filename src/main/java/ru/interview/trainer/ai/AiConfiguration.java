package ru.interview.trainer.ai;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

@Configuration
@EnableConfigurationProperties({AiSettings.class, AiLimits.class})
class AiConfiguration {}
