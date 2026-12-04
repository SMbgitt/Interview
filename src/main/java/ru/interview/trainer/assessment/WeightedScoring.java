package ru.interview.trainer.assessment;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Component;

@Component
public class WeightedScoring implements ScoringStrategy {
    public static final String VERSION = "weighted-v1";
    private static final BigDecimal MAX = BigDecimal.valueOf(100);

    @Override public String version() { return VERSION; }

    @Override
    public Grade grade(BigDecimal correctness, BigDecimal depth) {
        check(correctness);
        check(depth);
        BigDecimal factor = new BigDecimal("0.7").add(depth.movePointLeft(2).multiply(new BigDecimal("0.3")));
        return new Grade(round(correctness), round(depth), round(correctness.multiply(factor)));
    }

    @Override
    public Grade closed(Set<Long> selected, Set<Long> correct) {
        BigDecimal value = selected.equals(correct) ? MAX : BigDecimal.ZERO;
        return grade(value, value);
    }

    @Override
    public BigDecimal total(List<Weighted> answers) {
        if (answers.isEmpty()) throw new IllegalArgumentException("Для расчёта нужен хотя бы один ответ");
        BigDecimal sum = BigDecimal.ZERO;
        long weight = 0;
        for (Weighted answer : answers) {
            check(answer.score());
            if (answer.difficulty() < 1 || answer.difficulty() > 3) {
                throw new IllegalArgumentException("Сложность должна быть от 1 до 3");
            }
            sum = sum.add(answer.score().multiply(BigDecimal.valueOf(answer.difficulty())));
            weight += answer.difficulty();
        }
        return sum.divide(BigDecimal.valueOf(weight), 2, RoundingMode.HALF_UP);
    }

    private static void check(BigDecimal value) {
        if (value.signum() < 0 || value.compareTo(MAX) > 0) {
            throw new IllegalArgumentException("Оценка должна быть от 0 до 100");
        }
    }

    private static BigDecimal round(BigDecimal value) {
        return value.setScale(2, RoundingMode.HALF_UP);
    }
}
