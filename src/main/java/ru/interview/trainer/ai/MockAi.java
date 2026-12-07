package ru.interview.trainer.ai;

import java.math.BigDecimal;
import java.util.List;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import ru.interview.trainer.assessment.OpenAnswerEvaluator;

@Component
@ConditionalOnProperty(name = "interview.ai.mode", havingValue = "MOCK")
class MockInterviewer implements InterviewProvider {
    @Override public AiReply<String> clarify(InterviewProvider.Input input) {
        String question = input.clarifications().isEmpty() ? "Какое ограничение вашего подхода важно учитывать?" : null;
        return new AiReply<>(question, "local-mock", AiPrompts.INTERVIEWER, null);
    }
}

@Component
@ConditionalOnProperty(name = "interview.ai.mode", havingValue = "MOCK")
class MockEvaluator implements OpenAnswerEvaluator {
    @Override public AiReply<Evaluation> evaluate(OpenAnswerEvaluator.Input input) {
        return new AiReply<>(new Evaluation(BigDecimal.valueOf(90), BigDecimal.valueOf(80),
                "Демонстрационная оценка MOCK. Содержимое ответа не анализировалось.",
                List.of(), List.of(), List.of(), List.of("Подключите реальный оценщик для персонального разбора.")),
                "local-mock", AiPrompts.EVALUATOR, null);
    }
}
