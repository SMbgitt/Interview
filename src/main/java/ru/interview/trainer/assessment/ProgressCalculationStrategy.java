package ru.interview.trainer.assessment;

import java.util.List;
import ru.interview.trainer.assessment.AttemptData.Context;
import ru.interview.trainer.assessment.AttemptData.Item;
import ru.interview.trainer.assessment.AttemptData.TopicResult;

/** Interprets assessed answers separately for each diagnostic topic. */
public interface ProgressCalculationStrategy {
    List<TopicResult> topics(Context context, List<Item> items, ScoringStrategy scoring);
}
