package ru.interview.trainer.assessment;

import java.math.BigDecimal;
import java.util.List;
import ru.interview.trainer.ai.AiReply;
import ru.interview.trainer.ai.InterviewProvider.Turn;

/** A future evaluator returns evidence from the submitted text and the frozen rubric. */
public interface OpenAnswerEvaluator {
    AiReply<Evaluation> evaluate(Input input);

    record Input(String direction, String qualification, int difficulty, String question, String reference,
                 String criteria, String answer, List<Turn> clarifications) {}
    record Evaluation(BigDecimal correctness, BigDecimal depth, String feedback, List<String> strengths,
                      List<String> mistakes, List<String> missingConcepts, List<String> recommendations) {}
}
