package ru.interview.trainer.assessment;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import ru.interview.trainer.ai.AiReply;
import ru.interview.trainer.ai.InterviewProvider.Turn;
import ru.interview.trainer.assessment.OpenAnswerEvaluator.Evaluation;

@Repository
public class InterviewHistory {
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;

    InterviewHistory(JdbcTemplate jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    public record Detail(String mode, String model, String promptVersion, Evaluation evaluation) {}
    record Clarification(long id, String question, String answer) {}
    record State(boolean closed, String error) {}

    State state(long item) {
        return jdbc.queryForObject("SELECT clarification_closed,ai_error FROM session_answers WHERE id=?",
                (row, index) -> new State(row.getBoolean(1), row.getString(2)), item);
    }

    List<Clarification> clarifications(long item) {
        return jdbc.query("""
                SELECT id,question,answer FROM interview_clarifications WHERE session_answer_id=? ORDER BY position
                """, (row, index) -> new Clarification(row.getLong(1), row.getString(2), row.getString(3)), item);
    }

    List<Turn> transcript(long item) {
        return clarifications(item).stream().map(row -> new Turn(row.question(), row.answer())).toList();
    }

    void addClarification(long item, int position, String question) {
        jdbc.update("INSERT INTO interview_clarifications(session_answer_id,position,question) VALUES (?,?,?)",
                item, position, question);
    }

    void answerClarification(long item, long id, String answer) {
        jdbc.update("""
                UPDATE interview_clarifications SET answer=? WHERE id=? AND session_answer_id=? AND answer IS NULL
                """, answer, id, item);
    }

    void closeClarifications(long item) {
        jdbc.update("UPDATE session_answers SET clarification_closed=true WHERE id=?", item);
    }

    boolean exists(UUID id) {
        return Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM interview_ai_calls WHERE id=?)",
                Boolean.class, id));
    }

    boolean busy(long attempt) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS(SELECT 1 FROM interview_ai_calls WHERE user_test_id=? AND status='RUNNING' AND expires_at>now())
                """, Boolean.class, attempt));
    }

    void expire(long attempt) {
        jdbc.update("""
                UPDATE interview_ai_calls SET status='ERROR',finished_at=now(),error_code='EXPIRED'
                WHERE user_test_id=? AND status='RUNNING' AND expires_at<=now()
                """, attempt);
    }

    int count(long attempt) {
        return jdbc.queryForObject("SELECT count(*) FROM interview_ai_calls WHERE user_test_id=?", Integer.class, attempt);
    }

    boolean demonstration(AttemptData.Attempt attempt) {
        return "MOCK".equals(attempt.aiMode()) || "MIXED".equals(attempt.aiMode())
                || Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS(SELECT 1 FROM interview_ai_calls WHERE user_test_id=? AND mode='MOCK')
                """, Boolean.class, attempt.id()));
    }

    void pinMode(long attempt, String mode) {
        jdbc.update("UPDATE user_tests SET ai_mode=? WHERE id=? AND ai_mode IS NULL", mode, attempt);
    }

    int evaluationFailures(long attempt) {
        return jdbc.queryForObject("""
                SELECT count(*) FROM interview_ai_calls
                WHERE user_test_id=? AND operation='EVALUATE' AND status='ERROR' AND error_code IS NOT NULL
                """, Integer.class, attempt);
    }

    boolean claim(UUID id, long attempt, long item, String operation, String mode, String model, String version,
                  long leaseSeconds, java.math.BigDecimal reservation) {
        return jdbc.update("""
                INSERT INTO interview_ai_calls(id,user_test_id,session_answer_id,operation,mode,model,prompt_version,status,
                                               expires_at,reserved_cost)
                VALUES (?,?,?,?,?,?,?,'RUNNING',now()+ (? * interval '1 second'),?) ON CONFLICT(id) DO NOTHING
                """, id, attempt, item, operation, mode, model, version, leaseSeconds, reservation) == 1;
    }

    boolean finishCall(UUID id, String model, String error, AiReply.Usage usage) {
        return jdbc.update("""
                UPDATE interview_ai_calls SET status=?,model=coalesce(?,model),finished_at=now(),
                    input_tokens=?,output_tokens=?,cost=?,error_code=? WHERE id=? AND status='RUNNING'
                """, error == null ? "DONE" : "ERROR", model, usage == null ? null : usage.inputTokens(),
                usage == null ? null : usage.outputTokens(), usage == null ? null : usage.cost(), error, id) == 1;
    }

    void error(long item, String code) {
        jdbc.update("UPDATE session_answers SET ai_error=? WHERE id=?", code, item);
    }

    void grade(long item, ScoringStrategy.Grade score, Detail detail) {
        try {
            int updated = jdbc.update("""
                    UPDATE session_answers SET score_percentage=?,depth_percentage=?,score=?,
                                               evaluation_detail=?::jsonb,evaluated_at=now(),ai_error=NULL
                    WHERE id=? AND score IS NULL AND answered_at IS NOT NULL
                    """,
                    score.correctness(), score.depth(), score.score(), json.writeValueAsString(detail), item);
            if (updated != 1) return;
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Не удалось сохранить оценку", e);
        }
        List<Object[]> rows = new ArrayList<>();
        for (String recommendation : detail.evaluation().recommendations()) rows.add(new Object[]{item, recommendation});
        if (!rows.isEmpty()) jdbc.batchUpdate("""
                INSERT INTO answer_recommendation(session_answer_id,comment) VALUES (?,?)
                """, rows);
    }

    Detail detail(long item) {
        String data = jdbc.queryForObject("SELECT evaluation_detail FROM session_answers WHERE id=?", String.class, item);
        if (data == null) return null;
        try {
            return json.readValue(data, Detail.class);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Не удалось прочитать оценку", e);
        }
    }
}
