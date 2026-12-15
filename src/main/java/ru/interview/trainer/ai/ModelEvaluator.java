package ru.interview.trainer.ai;

import java.util.Map;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.stereotype.Component;
import ru.interview.trainer.assessment.OpenAnswerEvaluator;

@Component
@ConditionalOnExpression("!'${interview.ai.mode}'.equalsIgnoreCase('MOCK')")
public class ModelEvaluator implements OpenAnswerEvaluator {
    private final ChatCompletionClient client;
    private final AiSettings settings;
    private final String prompt = AiPrompts.load(AiPrompts.EVALUATOR);

    public ModelEvaluator(ChatCompletionClient client, AiSettings settings) {
        this.client = client;
        this.settings = settings;
    }

    @Override public AiReply<Evaluation> evaluate(Input input) {
        var options = settings.activeEvaluatorModel().startsWith("openai/gpt-5")
                ? Map.<String, Object>of("reasoning", Map.of("effort", "low", "exclude", true))
                : Map.<String, Object>of();
        String instructions = settings.mode() == AiSettings.Mode.DEEPSEEK ? prompt + """

                Пример формата JSON: {"correctness":0,"depth":0,"feedback":"Обратная связь",
                "strengths":[],"mistakes":[],"missingConcepts":[],"recommendations":[]}
                """ : prompt;
        var reply = client.complete(settings.activeEvaluatorModel(), AiPrompts.EVALUATOR, instructions,
                input, AiOutput.EVALUATION, options);
        return new AiReply<>(AiOutput.evaluation(reply), reply.model(), reply.promptVersion(), reply.usage());
    }
}
