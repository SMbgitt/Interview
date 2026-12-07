package ru.interview.trainer.ai;

import java.util.Map;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import ru.interview.trainer.assessment.OpenAnswerEvaluator;

@Component
@ConditionalOnProperty(name = "interview.ai.mode", havingValue = "OPENROUTER")
public class RouterEvaluator implements OpenAnswerEvaluator {
    private final OpenRouterClient client;
    private final AiSettings settings;
    private final String prompt = AiPrompts.load(AiPrompts.EVALUATOR);

    public RouterEvaluator(OpenRouterClient client, AiSettings settings) {
        this.client = client;
        this.settings = settings;
    }

    @Override public AiReply<Evaluation> evaluate(Input input) {
        var options = settings.evaluatorModel().startsWith("openai/gpt-5")
                ? Map.<String, Object>of("reasoning", Map.of("effort", "low", "exclude", true))
                : Map.<String, Object>of();
        var reply = client.complete(settings.evaluatorModel(), AiPrompts.EVALUATOR, prompt, input, AiOutput.EVALUATION, options);
        return new AiReply<>(AiOutput.evaluation(reply), reply.model(), reply.promptVersion(), reply.usage());
    }
}
