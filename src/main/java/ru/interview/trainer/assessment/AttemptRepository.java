package ru.interview.trainer.assessment;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import ru.interview.trainer.assessment.AttemptData.*;

@Repository
public class AttemptRepository {
    private static final String TESTS = """
            SELECT t.id, t.title, t.test_type, t.target_type, t.target_id,
                   coalesce(t.target_direction_id, chapter.direction_id) AS direction
            FROM tests t LEFT JOIN topics topic ON topic.id = t.target_topic_id
            LEFT JOIN chapters chapter ON chapter.id = coalesce(t.target_chapter_id, topic.chapter_id)
            """;

    private final JdbcTemplate jdbc;
    private final ObjectMapper json;

    public AttemptRepository(JdbcTemplate jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    List<Test> tests(long direction) {
        return jdbc.query(TESTS + " WHERE coalesce(t.target_direction_id, chapter.direction_id) = ? ORDER BY t.test_type,t.id",
                this::mapTest, direction);
    }

    List<Test> textInterviews() {
        return jdbc.query(TESTS + """
                 WHERE t.test_type='MOCK' AND EXISTS (
                    SELECT 1 FROM questions q JOIN question_types k ON k.id=q.question_type_id
                    JOIN topics p ON p.id=q.topic_id JOIN chapters c ON c.id=p.chapter_id
                    WHERE q.test_id=t.id AND c.direction_id=t.target_direction_id AND k.question_type='OPEN'
                      AND NOT q.archived AND NOT q.ai_generated
                      AND btrim(coalesce(q.reference_answer,'')) <> '' AND btrim(coalesce(q.evaluation_criteria,'')) <> ''
                 ) ORDER BY t.title,t.id
                """, this::mapTest);
    }

    Optional<Test> test(long id) {
        return jdbc.query(TESTS + " WHERE t.id = ?", this::mapTest, id).stream().findFirst();
    }

    private Test mapTest(ResultSet row, int index) throws SQLException {
        return new Test(row.getLong("id"), row.getString("title"), row.getString("test_type"), row.getLong("direction"),
                row.getString("target_type"), row.getLong("target_id"));
    }

    void lockBank() {
        jdbc.execute("SELECT pg_advisory_xact_lock_shared(527034, 2)");
    }

    Program program(long direction) {
        return jdbc.queryForObject("""
                SELECT d.name,l.name FROM directions d JOIN levels l ON d.level_id=l.id WHERE d.id=?
                """, (row, index) -> new Program(row.getString(1), row.getString(2)), direction);
    }

    List<Topic> topics(long direction) {
        return jdbc.query("""
                SELECT p.id,p.name,p.level_amount FROM topics p JOIN chapters c ON c.id=p.chapter_id
                WHERE c.direction_id=? ORDER BY c.sort_order,p.sort_order,p.id
                """, (row, index) -> new Topic(row.getLong(1), row.getString(2), row.getInt(3), 0), direction);
    }

    List<BankQuestion> bank(Test test) {
        return jdbc.query("""
                SELECT q.id, q.topic_id, q.text, k.question_type, q.difficulty, q.reference_answer,
                       q.evaluation_criteria, coalesce(options.items, '[]'::jsonb), q.hint
                FROM questions q JOIN question_types k ON k.id=q.question_type_id
                JOIN topics p ON p.id=q.topic_id JOIN chapters c ON c.id=p.chapter_id
                JOIN tests t ON t.id=q.test_id
                LEFT JOIN LATERAL (
                    SELECT jsonb_agg(jsonb_build_object('id', a.id, 'text', a.text, 'correct', a.is_correct)
                                      ORDER BY a.id) AS items
                    FROM question_answers a WHERE a.question_id=q.id AND NOT a.archived
                ) options ON true
                WHERE q.test_id=? AND c.direction_id=? AND NOT q.archived AND NOT q.ai_generated
                  AND (t.target_type='DIRECTION'
                       OR (t.target_type='CHAPTER' AND t.target_id=c.id)
                       OR (t.target_type='TOPIC' AND t.target_id=p.id))
                ORDER BY q.id
                """, (row, index) -> new BankQuestion(row.getLong(1),
                new QuestionSnapshot(row.getLong(2), row.getString(3), row.getString(4), row.getInt(5),
                        row.getString(6), row.getString(7), List.of(decode(row.getString(8), Option[].class)), row.getString(9))),
                test.id(), test.directionId());
    }

    Optional<Long> insert(long owner, UUID key, String version, Context context, Long plan, String aiMode) {
        return jdbc.query("""
                INSERT INTO user_tests(user_id,test_id,request_key,scoring_version,attempt_context,user_plan_id,ai_mode)
                VALUES (?,?,?,?,?::jsonb,?,?) ON CONFLICT (user_id,request_key) DO NOTHING RETURNING id
                """, (row, index) -> row.getLong(1), owner, context.test().id(), key, version, encode(context), plan, aiMode)
                .stream().findFirst();
    }

    Optional<Long> activeDiagnostic(long plan, long owner) {
        return jdbc.query("""
                SELECT id FROM user_tests WHERE user_plan_id=? AND user_id=? AND status='IN_PROGRESS'
                    AND attempt_context->'test'->>'type'='DIAGNOSTIC' ORDER BY id LIMIT 1
                """, (row, index) -> row.getLong(1), plan, owner).stream().findFirst();
    }

    Optional<Attempt> byKey(long owner, UUID key) {
        return jdbc.query("""
                SELECT * FROM user_tests WHERE user_id=? AND request_key=?
                """, this::attempt, owner, key).stream().findFirst();
    }

    Optional<Attempt> find(long id, long owner, boolean lock) {
        return jdbc.query("""
                SELECT * FROM user_tests WHERE id=? AND user_id=? AND attempt_context IS NOT NULL
                """ + (lock ? " FOR UPDATE" : ""), this::attempt, id, owner).stream().findFirst();
    }

    List<Attempt> history(long owner) {
        return jdbc.query("""
                SELECT * FROM user_tests WHERE user_id=? AND attempt_context IS NOT NULL
                ORDER BY started_at DESC,id DESC
                """, this::attempt, owner);
    }

    List<Attempt> history(long owner, long plan) {
        return jdbc.query("""
                SELECT * FROM user_tests WHERE user_id=? AND user_plan_id=? AND attempt_context IS NOT NULL
                ORDER BY started_at DESC,id DESC
                """, this::attempt, owner, plan);
    }

    Optional<Attempt> latestInProgress(long owner, long plan, String mode) {
        return jdbc.query("""
                SELECT * FROM user_tests
                WHERE user_id=? AND user_plan_id=? AND status='IN_PROGRESS'
                  AND attempt_context IS NOT NULL AND (ai_mode IS NULL OR ai_mode=?)
                ORDER BY started_at DESC,id DESC LIMIT 1
                """, this::attempt, owner, plan, mode).stream().findFirst();
    }

    private Attempt attempt(ResultSet row, int index) throws SQLException {
        String diagnostic = row.getString("diagnostic_result");
        return new Attempt(row.getLong("id"), row.getString("status"), row.getString("scoring_version"),
                decode(row.getString("attempt_context"), Context.class), row.getBigDecimal("final_score"),
                row.getObject("started_at", OffsetDateTime.class),
                diagnostic == null ? null : decode(diagnostic, DiagnosticResult.class), row.getObject("user_plan_id", Long.class),
                row.getString("ai_mode"));
    }

    void reserve(long attemptId, BankQuestion question) {
        long session = jdbc.queryForObject("""
                INSERT INTO session_answers(question_id,user_test_id,question_snapshot) VALUES (?,?,?::jsonb)
                RETURNING id
                """, Long.class, question.id(), attemptId, encode(question.snapshot()));
        jdbc.batchUpdate("""
                INSERT INTO attempt_question_options(session_answer_id,question_id,question_answer_id) VALUES (?,?,?)
                """, question.snapshot().options().stream()
                .map(option -> new Object[]{session, question.id(), option.id()}).toList());
    }

    List<Item> items(long attemptId) {
        return jdbc.query("""
                SELECT * FROM session_answers WHERE user_test_id=? ORDER BY position NULLS LAST,id
                """, (row, index) -> new Item(row.getLong("id"), row.getLong("question_id"),
                row.getObject("position", Integer.class), decode(row.getString("question_snapshot"), QuestionSnapshot.class),
                row.getObject("answered_at") != null, row.getString("user_text"), row.getBigDecimal("score"),
                row.getBigDecimal("score_percentage"), row.getBigDecimal("depth_percentage")), attemptId);
    }

    void issue(long id, int position) {
        jdbc.update("UPDATE session_answers SET position=? WHERE id=?", position, id);
    }

    void answer(Item item, String text, Set<Long> selected, ScoringStrategy.Grade grade) {
        jdbc.batchUpdate("INSERT INTO selected_answers(session_answer_id,question_id,question_answer_id) VALUES (?,?,?)",
                selected.stream().map(option -> new Object[]{item.id(), item.questionId(), option}).toList());
        jdbc.update("""
                UPDATE session_answers SET user_text=?, score=?, score_percentage=?, depth_percentage=?, answered_at=now()
                WHERE id=?
                """, text, grade == null ? null : grade.score(), grade == null ? null : grade.correctness(),
                grade == null ? null : grade.depth(), item.id());
    }

    List<Long> selected(long item) {
        return jdbc.queryForList("SELECT question_answer_id FROM selected_answers WHERE session_answer_id=?", Long.class, item);
    }

    void complete(long attempt, int correct, BigDecimal score, DiagnosticResult diagnostic) {
        jdbc.update("""
                UPDATE user_tests SET correct_count=?, final_score=?, diagnostic_result=?::jsonb,
                                      status='COMPLETED', completed_at=now()
                WHERE id=? AND status='IN_PROGRESS'
                """, correct, score, diagnostic == null ? null : encode(diagnostic), attempt);
        jdbc.update("""
                DELETE FROM attempt_question_options WHERE session_answer_id IN
                    (SELECT id FROM session_answers WHERE user_test_id=? AND position IS NULL)
                """, attempt);
        jdbc.update("DELETE FROM session_answers WHERE user_test_id=? AND position IS NULL", attempt);
    }

    private String encode(Object value) {
        try {
            return json.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Не удалось сохранить снимок попытки", e);
        }
    }

    private <T> T decode(String value, Class<T> type) {
        try {
            return json.readValue(value, type);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Не удалось прочитать снимок попытки", e);
        }
    }

    record BankQuestion(long id, QuestionSnapshot snapshot) {}
}
