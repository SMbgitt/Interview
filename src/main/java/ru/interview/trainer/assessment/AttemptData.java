package ru.interview.trainer.assessment;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;

public final class AttemptData {
    private AttemptData() {}

    public record Topic(long id, String name, int levels, int maximumDifficulty) {}
    public record Test(long id, String title, String type, long directionId, String targetType, long targetId) {
        public Test(long id, String title, String type, long directionId) {
            this(id, title, type, directionId, "DIRECTION", directionId);
        }
        public boolean diagnostic() { return "DIAGNOSTIC".equals(type); }
        public boolean mockInterview() { return "MOCK".equals(type); }
        public boolean standalone() { return diagnostic() || mockInterview() || "PRACTICE".equals(type); }
    }
    public record Program(String direction, String qualification) {}
    public record Context(Test test, List<Topic> topics, int budget, int threshold, int minimumEvidence, Program program) {
        public Context(Test test, List<Topic> topics, int budget, int threshold, int minimumEvidence) {
            this(test, topics, budget, threshold, minimumEvidence, null);
        }
    }
    public record Option(long id, String text, boolean correct) {}
    public record QuestionSnapshot(long topicId, String text, String type, int difficulty,
                                   String reference, String criteria, List<Option> options, String hint) {
        public QuestionSnapshot(long topicId, String text, String type, int difficulty,
                                String reference, String criteria, List<Option> options) {
            this(topicId, text, type, difficulty, reference, criteria, options, null);
        }
        public boolean open() { return "OPEN".equals(type); }
    }
    public record Item(long id, long questionId, Integer position, QuestionSnapshot snapshot,
                       boolean answered, String answer, BigDecimal score, BigDecimal correctness, BigDecimal depth) {}
    public record Attempt(long id, String status, String version, Context context, BigDecimal score,
                          OffsetDateTime started, DiagnosticResult diagnosticResult, Long planId, String aiMode) {}
    public record Choice(long id, String text) {}
    public record Prompt(long id, int position, String text, String type, List<Choice> options, String hint) {}
    public record TopicResult(Topic topic, long answered, BigDecimal score, boolean mastered) {}
    public record DiagnosticResult(List<TopicResult> topics, long initialLevel) {}
    public record Result(Attempt attempt, List<TopicResult> topics, long initialLevel, List<Feedback> feedback,
                         InterviewMetrics interviewMetrics) {}
    public record InterviewMetrics(BigDecimal correctness, BigDecimal depth, int questions, boolean demonstration) {}
    public record Feedback(int position, String text, List<String> selected, List<String> correct,
                           String answer, BigDecimal score, BigDecimal correctness, BigDecimal depth,
                           String reference, String criteria, InterviewHistory.Detail ai,
                           List<ru.interview.trainer.ai.InterviewProvider.Turn> clarifications) {}
}
