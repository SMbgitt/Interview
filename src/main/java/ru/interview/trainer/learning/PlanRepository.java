package ru.interview.trainer.learning;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import ru.interview.trainer.learning.PlanData.*;

@Repository
class PlanRepository {
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;

    PlanRepository(JdbcTemplate jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    Optional<Curriculum> curriculum(long direction) {
        var info = jdbc.query("""
                SELECT d.name,l.name FROM directions d JOIN levels l ON l.id=d.level_id WHERE d.id=?
                """, (row, index) -> List.of(row.getString(1), row.getString(2)), direction);
        if (info.isEmpty()) return Optional.empty();
        var topics = jdbc.query("""
                SELECT t.id,c.id,c.name,t.name,t.level_amount FROM topics t JOIN chapters c ON c.id=t.chapter_id
                WHERE c.direction_id=? ORDER BY c.sort_order,t.sort_order
                """, (row, index) -> new Topic(row.getLong(1), row.getLong(2), row.getString(3),
                row.getString(4), row.getInt(5)), direction);
        return Optional.of(new Curriculum(info.getFirst().get(0), info.getFirst().get(1), topics));
    }

    Optional<Long> insert(long owner, long direction, int target, Curriculum curriculum) {
        return jdbc.query("""
                INSERT INTO user_plans(user_id,direction_id,target_level,status,curriculum)
                VALUES (?,?,?,'DIAGNOSTIC',?::jsonb)
                ON CONFLICT (user_id,direction_id) WHERE status IN ('DIAGNOSTIC','ACTIVE') AND NOT demo_history DO NOTHING
                RETURNING id
                """, (row, index) -> row.getLong(1), owner, direction, target, encode(curriculum)).stream().findFirst();
    }

    Optional<Long> unfinished(long owner, long direction) {
        return jdbc.query("""
                SELECT id FROM user_plans WHERE user_id=? AND direction_id=? AND status IN ('DIAGNOSTIC','ACTIVE')
                    AND curriculum IS NOT NULL AND NOT demo_history
                """, (row, index) -> row.getLong(1), owner, direction).stream().findFirst();
    }

    Optional<Plan> find(long id, long owner, boolean lock) {
        return jdbc.query("SELECT * FROM user_plans WHERE id=? AND user_id=? AND curriculum IS NOT NULL"
                + (lock ? " FOR UPDATE" : ""), this::map, id, owner).stream().findFirst();
    }

    List<Plan> list(long owner) {
        return jdbc.query("""
                SELECT * FROM user_plans WHERE user_id=? AND curriculum IS NOT NULL
                ORDER BY CASE WHEN status='COMPLETED' THEN 1 ELSE 0 END, created_at DESC,id DESC
                """, this::map, owner);
    }

    void lockBank() { jdbc.execute("SELECT pg_advisory_xact_lock_shared(527034, 2)"); }

    private Plan map(ResultSet row, int index) throws SQLException {
        return new Plan(row.getLong("id"), row.getLong("direction_id"), row.getString("status"),
                row.getInt("start_level"), row.getInt("target_level"), decode(row.getString("curriculum")),
                row.getObject("completed_at", OffsetDateTime.class), row.getObject("final_attempt_id", Long.class),
                row.getBoolean("demo_history"));
    }

    void initialize(long id, Curriculum curriculum) {
        jdbc.batchUpdate("INSERT INTO user_topic_progress(user_plan_id,topic_id,status) VALUES (?,?,'NOT_STARTED')",
                curriculum.topics().stream().map(topic -> new Object[]{id, topic.id()}).toList());
    }

    Map<Long, Status> statuses(long id) {
        return jdbc.query("SELECT topic_id,status FROM user_topic_progress WHERE user_plan_id=?", rows -> {
            Map<Long, Status> result = new LinkedHashMap<>();
            while (rows.next()) result.put(rows.getLong(1), Status.valueOf(rows.getString(2)));
            return result;
        }, id);
    }

    Map<Long, Map<Long, Status>> statusesForOwner(long owner) {
        return jdbc.query("""
                SELECT s.user_plan_id,s.topic_id,s.status FROM user_topic_progress s
                JOIN user_plans p ON p.id=s.user_plan_id WHERE p.user_id=? AND p.curriculum IS NOT NULL
                """, rows -> {
            Map<Long, Map<Long, Status>> result = new LinkedHashMap<>();
            while (rows.next()) result.computeIfAbsent(rows.getLong(1),key -> new LinkedHashMap<>())
                    .put(rows.getLong(2),Status.valueOf(rows.getString(3)));
            return result;
        },owner);
    }

    Map<Long, BigDecimal> finalScoresForOwner(long owner) {
        return jdbc.query("""
                SELECT p.id,t.final_score FROM user_plans p JOIN user_tests t ON t.id=p.final_attempt_id
                WHERE p.user_id=?
                """, rows -> {
            Map<Long, BigDecimal> result = new LinkedHashMap<>();
            while (rows.next()) result.put(rows.getLong(1),rows.getBigDecimal(2));
            return result;
        },owner);
    }

    Map<Long, Map<Long, PlanProgress.Scores>> scoresForOwner(long owner) {
        return jdbc.query("""
                SELECT DISTINCT ON (user_plan_id,topic) user_plan_id,topic,final_score,
                    max(final_score) OVER (PARTITION BY user_plan_id,topic) best
                FROM (
                    SELECT user_plan_id,(attempt_context->'test'->>'targetId')::bigint topic,
                        final_score,completed_at,id
                    FROM user_tests WHERE user_id=? AND user_plan_id IS NOT NULL AND status='COMPLETED'
                      AND attempt_context->'test'->>'type'='TOPIC_INTERVIEW'
                      AND coalesce(ai_mode,'OPENROUTER') NOT IN ('MOCK','MIXED')
                      AND NOT EXISTS (SELECT 1 FROM interview_ai_calls c
                                      WHERE c.user_test_id=user_tests.id AND c.mode='MOCK')
                ) historical ORDER BY user_plan_id,topic,completed_at DESC,id DESC
                """, rows -> {
            Map<Long, Map<Long, PlanProgress.Scores>> result = new LinkedHashMap<>();
            while (rows.next()) result.computeIfAbsent(rows.getLong(1),key -> new LinkedHashMap<>())
                    .put(rows.getLong(2),new PlanProgress.Scores(rows.getBigDecimal(4),rows.getBigDecimal(3)));
            return result;
        },owner);
    }

    Map<Long, PlanProgress.Scores> scores(long id) {
        return jdbc.query("""
                SELECT DISTINCT ON (topic) topic, final_score, max(final_score) OVER (PARTITION BY topic) AS best
                FROM (
                    SELECT (attempt_context->'test'->>'targetId')::bigint AS topic, final_score, completed_at, id
                    FROM user_tests WHERE user_plan_id=? AND status='COMPLETED'
                      AND attempt_context->'test'->>'type'='TOPIC_INTERVIEW'
                      AND coalesce(ai_mode,'OPENROUTER') NOT IN ('MOCK','MIXED')
                      AND NOT EXISTS (SELECT 1 FROM interview_ai_calls c
                                      WHERE c.user_test_id=user_tests.id AND c.mode='MOCK')
                ) results ORDER BY topic, completed_at DESC,id DESC
                """, rows -> {
            Map<Long, PlanProgress.Scores> result = new LinkedHashMap<>();
            while (rows.next()) result.put(rows.getLong(1), new PlanProgress.Scores(rows.getBigDecimal(3), rows.getBigDecimal(2)));
            return result;
        }, id);
    }

    void beginTopic(long id, long topic) {
        jdbc.update("""
                UPDATE user_topic_progress SET status='IN_PROGRESS',updated_at=now()
                WHERE user_plan_id=? AND topic_id=? AND status='NOT_STARTED'
                """, id, topic);
    }

    void masterTopic(long id, long topic, Status status, long attempt, int levels) {
        int changed = jdbc.update("""
                UPDATE user_topic_progress SET status=?,updated_at=now()
                WHERE user_plan_id=? AND topic_id=? AND status NOT IN ('COMPLETED','DIAGNOSTIC_PASSED')
                """, status.name(), id, topic);
        if (changed == 1) {
            jdbc.update("""
                    INSERT INTO plan_progress_events
                        (user_plan_id,topic_id,user_test_id,event_type,earned_levels,occurred_at)
                    SELECT ?,?,id,?,?,completed_at FROM user_tests WHERE id=?
                    """, id, topic, status.name(), levels, attempt);
        }
    }

    void activate(long id, int initial) {
        jdbc.update("""
                UPDATE user_plans SET status='ACTIVE', start_level=?,updated_at=now()
                WHERE id=? AND status='DIAGNOSTIC'
                """, initial, id);
    }

    void complete(long id, long attempt) {
        jdbc.update("""
                UPDATE user_plans SET status='COMPLETED',completed_at=now(),updated_at=now(),final_attempt_id=?
                WHERE id=? AND status='ACTIVE'
                """, attempt, id);
    }

    BigDecimal finalScore(long attempt) {
        return jdbc.queryForObject("SELECT final_score FROM user_tests WHERE id=?", BigDecimal.class, attempt);
    }

    private String encode(Curriculum curriculum) {
        try {
            return json.writeValueAsString(curriculum);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Не удалось сохранить состав плана", e);
        }
    }

    private Curriculum decode(String curriculum) {
        try {
            return json.readValue(curriculum, Curriculum.class);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Не удалось прочитать состав плана", e);
        }
    }
}
