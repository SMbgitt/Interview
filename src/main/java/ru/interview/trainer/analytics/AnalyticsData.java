package ru.interview.trainer.analytics;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import org.springframework.format.annotation.DateTimeFormat;

public final class AnalyticsData {
    private AnalyticsData() {}

    public record Filter(Long plan, Long direction, String qualification, Long chapter, Long topic, String type,
                         String status, @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                         @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                         String q, Boolean demo, String sort, Integer page) {
        public int offset() { return Math.min(1000, Math.max(0, page == null ? 0 : page)) * 20; }
        public boolean demoIncluded() { return Boolean.TRUE.equals(demo); }
    }

    public record Attempt(long id, Long plan, long direction, String title, String type, String qualification,
                          String status, OffsetDateTime date, BigDecimal score, String version,
                          boolean demo, BigDecimal correctness, BigDecimal depth, String models, String topics,
                          String errors, String questionSet, long openCount, BigDecimal topicScore, Long target) {}
    public record Summary(long count, long interviews, BigDecimal average, BigDecimal best) {}
    public record Topic(long id, String name, long count, BigDecimal best, BigDecimal latest,
                        BigDecimal change, OffsetDateTime date, Integer threshold) {}
    public record Recommendation(long attempt, long topic, String direction, String chapter, String name, String title,
                                 String question, OffsetDateTime date, BigDecimal score, String feedback,
                                 List<String> strengths, List<String> mistakes, List<String> missing,
                                 List<String> suggestions) {}
    public record Level(OffsetDateTime date, int earned, int total) {}
    public record Choice(long id, String name) {}
    public record Comparison(Attempt first, Attempt second, BigDecimal difference, boolean comparable,
                             List<String> newErrors, List<String> previousOnly) {}
}
