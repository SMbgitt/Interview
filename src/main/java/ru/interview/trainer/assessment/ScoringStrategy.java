package ru.interview.trainer.assessment;

import java.math.BigDecimal;
import java.util.List;
import java.util.Set;

/** Versioned rules for grading individual answers and aggregating scores. */
public interface ScoringStrategy {
    String version();
    Grade grade(BigDecimal correctness, BigDecimal depth);
    Grade closed(Set<Long> selected, Set<Long> correct);
    BigDecimal total(List<Weighted> answers);

    record Grade(BigDecimal correctness, BigDecimal depth, BigDecimal score) {}
    record Weighted(BigDecimal score, int difficulty) {}
}
