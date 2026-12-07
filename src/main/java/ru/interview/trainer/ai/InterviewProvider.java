package ru.interview.trainer.ai;

import java.util.List;

/** Suggests a clarification for the current approved question. */
public interface InterviewProvider {
    AiReply<String> clarify(Input input);

    record Turn(String question, String answer) {}
    record Input(String direction, String topic, String question, String answer, List<Turn> clarifications) {}
}
