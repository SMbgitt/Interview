package ru.interview.trainer.assessment;

import java.math.BigDecimal;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;
import ru.interview.trainer.assessment.AttemptData.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ScoringTest {
    private final WeightedScoring scoring = new WeightedScoring();

    @Test
    void appliesExactSetMatchingAndValidatesScores() {
        assertThat(scoring.closed(Set.of(1L, 2L), Set.of(2L, 1L)).score()).isEqualByComparingTo("100");
        assertThat(scoring.closed(Set.of(1L), Set.of(2L)).score()).isEqualByComparingTo("0");
        assertThat(scoring.closed(Set.of(1L), Set.of(1L, 2L)).score()).isEqualByComparingTo("0");
        assertThat(scoring.closed(Set.of(1L, 2L, 3L), Set.of(1L, 2L)).score()).isEqualByComparingTo("0");
        assertThat(scoring.grade(n(0), n(100)).score()).isEqualByComparingTo("0");
        assertThat(scoring.grade(n(90), n(60)).score()).isEqualByComparingTo("79.20");
        assertThat(scoring.grade(n(100), n(100)).depth()).isEqualByComparingTo("100");
        assertThatThrownBy(() -> scoring.grade(n(101), n(100))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> scoring.grade(n(100), n(-1))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> scoring.total(List.of())).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void weighsScoresByDifficulty() {
        assertThat(scoring.total(List.of(new ScoringStrategy.Weighted(n(100), 1),
                new ScoringStrategy.Weighted(n(60), 3)))).isEqualByComparingTo("70.00");
    }

    @Test
    void evaluatesNonconsecutiveTopicsIndependentlyAndLeavesUntestedUnknown() {
        var topics = List.of(new Topic(1, "Первая", 10, 3), new Topic(2, "Вторая", 10, 3),
                new Topic(3, "Третья", 10, 3), new Topic(4, "Четвёртая", 10, 0), new Topic(5, "Пятая", 10, 0));
        var context = new Context(new AttemptData.Test(1, "Диагностика", "DIAGNOSTIC", 1), topics, 12, 80, 2);
        var results = new DiagnosticProgress().topics(context,
                List.of(answer(1, 1, 100), answer(1, 3, 100), answer(2, 1, 100), answer(2, 3, 0),
                        answer(3, 2, 100), answer(3, 3, 100)), scoring);
        assertThat(results.stream().filter(TopicResult::mastered).map(row -> row.topic().id())).containsExactly(1L, 3L);
        assertThat(results.stream().filter(TopicResult::mastered).mapToInt(row -> row.topic().levels()).sum()).isEqualTo(20);
        assertThat(results.get(1).score()).isEqualByComparingTo("25.00");
        assertThat(results.get(3).score()).isNull();
        assertThat(results.get(4).score()).isNull();
    }

    private static Item answer(long topic, int difficulty, int score) {
        return new Item(1, 1, 1, new QuestionSnapshot(topic, "?", "SINGLE", difficulty, null, null, List.of()),
                true, null, n(score), n(score), n(score));
    }

    @Test
    void requiresTheFrozenThresholdEvenWithEnoughCorrectDifficulties() {
        var context = new Context(new AttemptData.Test(1, "Диагностика", "DIAGNOSTIC", 1),
                List.of(new Topic(1, "Первая", 10, 3)), 12, 80, 2);
        var answers = List.of(answer(1, 1, 100), answer(1, 2, 0), answer(1, 3, 100));
        var result = new DiagnosticProgress().topics(context, answers, scoring).getFirst();
        assertThat(result.score()).isEqualByComparingTo("66.67");
        assertThat(result.mastered()).isFalse();
    }

    private static BigDecimal n(int number) { return BigDecimal.valueOf(number); }
}
