package ru.interview.trainer.assessment;

import java.math.BigDecimal;
import java.util.List;

/** A future evaluator returns evidence from the submitted text and the frozen rubric. */
public interface OpenAnswerEvaluator {
    Evaluation evaluate(String question, String reference, String criteria, String answer);

    record Evaluation(BigDecimal correctness, BigDecimal depth, List<String> recommendations) {}
}
