package ru.interview.trainer.assessment;

import java.math.BigDecimal;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;
import ru.interview.trainer.assessment.AttemptData.Item;

@Component
public class AdaptiveQuestionSelection implements QuestionSelectionStrategy {
    @Override
    public Item next(List<Item> items, boolean diagnostic) {
        Map<Long, Integer> seen = new HashMap<>();
        Map<Long, Item> last = new HashMap<>();
        for (Item item : items) {
            if (item.position() != null) {
                long topic = item.snapshot().topicId();
                seen.merge(topic, 1, Integer::sum);
                last.merge(topic, item, (a, b) -> a.position() > b.position() ? a : b);
            }
        }

        // Coverage comes first. Within each topic, adapt the next difficulty to its own last answer.
        Comparator<Item> sequence = Comparator
                .comparingInt((Item item) -> diagnostic ? seen.getOrDefault(item.snapshot().topicId(), 0) : 0)
                .thenComparingInt(item -> diagnostic ? distance(item, last) : 0)
                .thenComparingLong(Item::questionId);
        return items.stream().filter(item -> item.position() == null).min(sequence).orElseThrow();
    }

    private static int distance(Item candidate, Map<Long, Item> last) {
        Item previous = last.get(candidate.snapshot().topicId());
        int goal = 1;
        if (previous != null) {
            boolean correct = previous.correctness() != null
                    && previous.correctness().compareTo(BigDecimal.valueOf(100)) == 0;
            goal = Math.clamp(previous.snapshot().difficulty() + (correct ? 1 : -1), 1, 3);
        }
        return Math.abs(candidate.snapshot().difficulty() - goal);
    }
}
