package ru.interview.trainer.learning;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;

public final class PlanData {
    private PlanData() {}

    public record Topic(long id, long chapterId, String chapter, String name, int levels) {}
    public record Curriculum(String direction, String qualification, List<Topic> topics) {}
    public record Plan(long id, long directionId, String status, int initialLevel, int targetLevel,
                       Curriculum curriculum, OffsetDateTime completedAt, Long finalAttemptId, boolean demoHistory) {}
    public enum Status {
        NOT_STARTED, IN_PROGRESS, DIAGNOSTIC_PASSED, COMPLETED;

        public boolean mastered() { return this == DIAGNOSTIC_PASSED || this == COMPLETED; }
    }

    public record TopicProgress(Topic topic, Status status, boolean accessible, BigDecimal best, BigDecimal latest) {}
    public record Progress(List<TopicProgress> topics, int current, long mastered) {
        public boolean allMastered() { return !topics.isEmpty() && mastered == topics.size(); }
    }
    public record Summary(Plan plan, Progress progress, BigDecimal finalScore) {}
}
