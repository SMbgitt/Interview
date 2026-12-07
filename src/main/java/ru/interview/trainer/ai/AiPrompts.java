package ru.interview.trainer.ai;

import java.io.UncheckedIOException;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import org.springframework.core.io.ClassPathResource;

public final class AiPrompts {
    public static final String INTERVIEWER = "interviewer-v1";
    public static final String EVALUATOR = "evaluator-v1";

    private AiPrompts() {}

    static String load(String version) {
        try {
            return new ClassPathResource("prompts/" + version + ".txt").getContentAsString(StandardCharsets.UTF_8);
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }
}
