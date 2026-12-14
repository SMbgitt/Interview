package ru.interview.trainer.learning;

import java.util.List;
import org.springframework.stereotype.Component;
import ru.interview.trainer.assessment.AttemptData.Test;
import ru.interview.trainer.assessment.AttemptService;
import ru.interview.trainer.learning.PlanData.Summary;

/** Recommends one visible action from the saved plan and existing assessment routes. */
@Component
public class PreparationNavigation {
    private final AttemptService attempts;

    public PreparationNavigation(AttemptService attempts) {
        this.attempts = attempts;
    }

    public Step next(long owner, Summary summary) {
        if (summary == null || summary.plan().demoHistory()) return null;
        return next(owner, summary, attempts.planTests(owner, summary.plan().id()));
    }

    Step next(long owner, Summary summary, List<Test> tests) {
        var plan = summary.plan();
        if (plan.demoHistory()) return null;
        if ("COMPLETED".equals(plan.status())) {
            return plan.finalAttemptId() == null ? null :
                    new Step("RESULT", plan.finalAttemptId(), "Подготовка завершена", "Посмотреть итог", null);
        }
        var pending = attempts.latestInProgress(owner, plan.id()).orElse(null);
        if (pending != null) {
            return new Step("RESUME", pending.id(), pending.context().test().title(), "Продолжить попытку", null);
        }
        if ("DIAGNOSTIC".equals(plan.status())) {
            return tests.stream().filter(Test::diagnostic).findFirst()
                    .map(test -> new Step("TEST", test.id(), "Входная диагностика", "Начать диагностику", null))
                    .orElse(null);
        }
        if (!"ACTIVE".equals(plan.status())) return null;
        if (summary.progress().allMastered()) {
            return tests.stream().filter(test -> "FINAL".equals(test.type())).findFirst()
                    .map(test -> new Step("TEST", test.id(), "Итоговое собеседование", "Перейти к финалу", null))
                    .orElse(null);
        }
        var topic = summary.progress().topics().stream()
                .filter(row -> row.accessible() && !row.status().mastered()).findFirst().orElse(null);
        if (topic == null) return null;
        return tests.stream()
                .filter(test -> "TOPIC_INTERVIEW".equals(test.type()) && test.targetId() == topic.topic().id())
                .findFirst()
                .map(test -> new Step("TEST", test.id(), topic.topic().name(), "Проверить знания", topic.topic().id()))
                .orElseGet(() -> new Step("MATERIAL", topic.topic().id(), topic.topic().name(), "Открыть материалы", null));
    }

    public record Step(String kind, long id, String title, String label, Long materials) {}
}
