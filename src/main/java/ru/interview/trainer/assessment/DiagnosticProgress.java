package ru.interview.trainer.assessment;

import java.math.BigDecimal;
import java.util.List;
import org.springframework.stereotype.Component;
import ru.interview.trainer.assessment.AttemptData.Context;
import ru.interview.trainer.assessment.AttemptData.Item;
import ru.interview.trainer.assessment.AttemptData.TopicResult;

@Component
public class DiagnosticProgress implements ProgressCalculationStrategy {
    @Override
    public List<TopicResult> topics(Context context, List<Item> items, ScoringStrategy scoring) {
        return context.topics().stream().map(topic -> {
            var assessed = items.stream().filter(item -> item.snapshot().topicId() == topic.id() && item.score() != null).toList();
            var evidence = assessed.stream().filter(item -> item.correctness().compareTo(BigDecimal.valueOf(100)) == 0)
                    .map(item -> item.snapshot().difficulty()).distinct().toList();
            var score = assessed.isEmpty() ? null : scoring.total(assessed.stream()
                    .map(item -> new ScoringStrategy.Weighted(item.score(), item.snapshot().difficulty())).toList());
            return new TopicResult(topic, assessed.size(), score, context.test().diagnostic()
                    && score != null && score.compareTo(BigDecimal.valueOf(context.threshold())) >= 0
                    && evidence.size() >= context.minimumEvidence() && evidence.contains(topic.maximumDifficulty()));
        }).toList();
    }
}
