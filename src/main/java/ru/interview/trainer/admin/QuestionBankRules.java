package ru.interview.trainer.admin;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

@Component
class QuestionBankRules {

    private static final String BANK = """
            FROM questions q
            JOIN question_types kind ON kind.id = q.question_type_id
            JOIN tests t ON t.id = q.test_id
            JOIN topics topic ON topic.id = q.topic_id
            JOIN chapters chapter ON chapter.id = topic.chapter_id
            """;

    private final JdbcTemplate jdbc;

    QuestionBankRules(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    void lockAuthoring() {
        // Several distinct records can participate in one bank rule; serialize admin writes.
        jdbc.execute("SELECT pg_advisory_xact_lock(527034, 2)");
    }

    void validate(AdminSection section, long id) {
        if (section == AdminSection.CHAPTERS || section == AdminSection.TOPICS) {
            rejectDirectionChangeForActivePlans(section, id);
        }
        String scope = switch (section) {
            case TESTS -> "t.id = ?";
            case CHAPTERS -> "chapter.id = ?";
            case TOPICS -> "topic.id = ?";
            case QUESTION_TYPES -> "kind.id = ?";
            case QUESTIONS -> "q.id = ?";
            case ANSWERS -> "q.id = (SELECT question_id FROM question_answers WHERE id = ?)";
            default -> null;
        };
        if (scope == null) {
            return;
        }

        rejectIfAny(scope, id, """
                (t.target_type = 'DIRECTION' AND t.target_id <> chapter.direction_id)
                OR (t.target_type = 'CHAPTER' AND t.target_id <> chapter.id)
                OR (t.target_type = 'TOPIC' AND t.target_id <> topic.id)
                """, "Тема вопроса должна входить в цель теста");
        rejectIfAny(scope, id, "t.test_type = 'DIAGNOSTIC' AND kind.question_type = 'OPEN'",
                "Для диагностики используются только закрытые вопросы");
        rejectIfAny(scope, id, """
                kind.question_type = 'OPEN' AND (
                    coalesce(btrim(q.reference_answer), '') = ''
                    OR coalesce(btrim(q.evaluation_criteria), '') = ''
                    OR EXISTS (SELECT 1 FROM question_answers a WHERE a.question_id = q.id AND NOT a.archived)
                )
                """, "Открытому вопросу нужны эталон и критерии, активные варианты недопустимы");
        rejectIfAny(scope, id, """
                kind.question_type = 'SINGLE' AND (
                    SELECT count(*) FROM question_answers a
                    WHERE a.question_id = q.id AND a.is_correct AND NOT a.archived
                ) > 1
                """, "У вопроса с одним выбором может быть только один активный правильный вариант");
    }

    private void rejectDirectionChangeForActivePlans(AdminSection section, long id) {
        String scope = section == AdminSection.CHAPTERS ? "c.id=?" : "t.id=?";
        String sql = """
                SELECT EXISTS (
                    SELECT 1 FROM user_topic_progress p JOIN user_plans plan ON plan.id=p.user_plan_id
                    JOIN topics t ON t.id=p.topic_id JOIN chapters c ON c.id=t.chapter_id
                    WHERE plan.curriculum IS NOT NULL AND plan.status IN ('DIAGNOSTIC','ACTIVE') AND NOT plan.demo_history
                      AND plan.direction_id<>c.direction_id AND
                """ + scope + ")";
        if (Boolean.TRUE.equals(jdbc.queryForObject(sql, Boolean.class, id))) {
            throw new AdminValidationException("Тема используется в незавершённом плане этого направления");
        }
    }

    private void rejectIfAny(String scope, long id, String rule, String message) {
        String sql = "SELECT EXISTS (SELECT 1 " + BANK + " WHERE " + scope + " AND (" + rule + "))";
        if (Boolean.TRUE.equals(jdbc.queryForObject(sql, Boolean.class, id))) {
            throw new AdminValidationException(message);
        }
    }
}
