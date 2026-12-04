package ru.interview.trainer.assessment;

import java.util.List;
import ru.interview.trainer.assessment.AttemptData.Item;

/** Chooses the next question from the frozen bank of an attempt. */
public interface QuestionSelectionStrategy {
    Item next(List<Item> items, boolean diagnostic);
}
