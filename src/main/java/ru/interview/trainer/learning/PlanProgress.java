package ru.interview.trainer.learning;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Map;
import org.springframework.stereotype.Component;
import ru.interview.trainer.learning.PlanData.*;

@Component
class PlanProgress {
    record Scores(BigDecimal best, BigDecimal latest) {}

    Progress calculate(Curriculum curriculum, Map<Long, Status> states, Map<Long, Scores> scores) {
        boolean prefixMastered = true;
        int current = 0;
        long mastered = 0;
        var rows = new ArrayList<TopicProgress>();
        for (Topic topic : curriculum.topics()) {
            Status status = states.getOrDefault(topic.id(), Status.NOT_STARTED);
            Scores marks = scores.get(topic.id());
            rows.add(new TopicProgress(topic, status, prefixMastered || status.mastered(),
                    marks == null ? null : marks.best(), marks == null ? null : marks.latest()));
            if (status.mastered()) {
                current += topic.levels();
                mastered++;
            } else {
                prefixMastered = false;
            }
        }
        return new Progress(java.util.List.copyOf(rows), current, mastered);
    }
}
