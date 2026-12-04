package ru.interview.trainer.learning;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import ru.interview.trainer.learning.PlanData.Curriculum;
import ru.interview.trainer.learning.PlanData.Status;
import ru.interview.trainer.learning.PlanData.Topic;
import ru.interview.trainer.learning.PlanData.TopicProgress;

import static org.assertj.core.api.Assertions.assertThat;

class PlanProgressTest {
    @Test
    void followsTheSavedOrderAndAllowsRepeatingAnAlreadyMasteredLaterTopic() {
        var curriculum = new Curriculum("Java", "Junior", List.of(
                new Topic(30, 2, "Основы", "Первая", 10),
                new Topic(7, 2, "Основы", "Вторая", 10),
                new Topic(4, 1, "Практика", "Третья", 10),
                new Topic(2, 1, "Практика", "Четвёртая", 10),
                new Topic(1, 1, "Практика", "Пятая", 10)));
        var calculation = new PlanProgress();
        var initial = calculation.calculate(curriculum, Map.of(30L, Status.DIAGNOSTIC_PASSED,
                4L, Status.DIAGNOSTIC_PASSED), Map.of());
        assertThat(initial.current()).isEqualTo(20);
        assertThat(initial.topics().stream().map(TopicProgress::accessible)).containsExactly(true, true, true, false, false);
        var next = calculation.calculate(curriculum, Map.of(30L, Status.DIAGNOSTIC_PASSED,
                4L, Status.DIAGNOSTIC_PASSED, 7L, Status.COMPLETED), Map.of());
        assertThat(next.current()).isEqualTo(30);
        assertThat(next.topics().stream().map(TopicProgress::accessible)).containsExactly(true, true, true, true, false);
        assertThat(next.allMastered()).isFalse();
    }
}
