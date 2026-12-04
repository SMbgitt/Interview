ALTER TABLE user_tests ADD COLUMN diagnostic_result jsonb;

-- Reproduce the V5 calculation for completed diagnostics. V5 checked the
-- evidence rule only; imposing the new score threshold here would change history.
WITH topic_results AS (
    SELECT attempt.id, entry.ordinality, entry.topic,
           evidence.answered, evidence.score,
           evidence.correct_difficulties >= (attempt.attempt_context->>'minimumEvidence')::int
               AND coalesce(evidence.has_maximum, false) AS mastered
    FROM user_tests attempt
    CROSS JOIN LATERAL jsonb_array_elements(attempt.attempt_context->'topics')
        WITH ORDINALITY AS entry(topic, ordinality)
    CROSS JOIN LATERAL (
        SELECT count(*) AS answered,
               round(sum(item.score * q.difficulty) / nullif(sum(q.difficulty), 0), 2) AS score,
               count(DISTINCT q.difficulty) FILTER (WHERE item.score_percentage = 100) AS correct_difficulties,
               bool_or(item.score_percentage = 100 AND q.difficulty = (entry.topic->>'maximumDifficulty')::int) AS has_maximum
        FROM session_answers item
        CROSS JOIN LATERAL (SELECT (item.question_snapshot->>'difficulty')::int AS difficulty) q
        WHERE item.user_test_id = attempt.id AND item.position IS NOT NULL AND item.answered_at IS NOT NULL
          AND item.score IS NOT NULL
          AND (item.question_snapshot->>'topicId')::bigint = (entry.topic->>'id')::bigint
    ) evidence
    WHERE attempt.status = 'COMPLETED' AND attempt.attempt_context->'test'->>'type' = 'DIAGNOSTIC'
), snapshots AS (
    SELECT id, jsonb_build_object(
        'topics', jsonb_agg(jsonb_build_object('topic', topic, 'answered', answered, 'score', score,
                                             'mastered', mastered) ORDER BY ordinality),
        'initialLevel', coalesce(sum((topic->>'levels')::bigint) FILTER (WHERE mastered), 0)
    ) AS result
    FROM topic_results GROUP BY id
)
UPDATE user_tests attempt SET diagnostic_result = snapshots.result
FROM snapshots WHERE snapshots.id = attempt.id;

ALTER TABLE user_tests ADD CONSTRAINT diagnostic_result_matches_attempt CHECK (
    (diagnostic_result IS NOT NULL) =
    (status = 'COMPLETED' AND coalesce(attempt_context->'test'->>'type' = 'DIAGNOSTIC', false))
);
