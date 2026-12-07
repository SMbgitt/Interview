ALTER TABLE user_tests ADD COLUMN ai_mode text CHECK (ai_mode IN ('MOCK','OPENROUTER','MIXED'));

-- Preserve mixed historical transcripts, but do not continue them using another provider.
WITH modes AS (
    SELECT user_test_id, CASE WHEN count(DISTINCT mode) = 1 THEN min(mode) ELSE 'MIXED' END AS mode
    FROM interview_ai_calls GROUP BY user_test_id
)
UPDATE user_tests t SET ai_mode=modes.mode FROM modes WHERE t.id=modes.user_test_id;

ALTER TABLE user_plans ADD COLUMN demo_history boolean NOT NULL DEFAULT false;

-- V8 allowed passing MOCK-assisted checks to change a plan. Archive their effect
-- as demonstration history instead of silently reconstructing a real curriculum.
UPDATE user_plans p SET demo_history=true
WHERE EXISTS (
    SELECT 1 FROM user_tests t JOIN interview_ai_calls a ON a.user_test_id=t.id
    WHERE t.user_plan_id=p.id AND t.status='COMPLETED'
      AND t.attempt_context->'test'->>'type' IN ('TOPIC_INTERVIEW','FINAL')
      AND t.final_score >= (t.attempt_context->>'threshold')::numeric
      AND a.mode='MOCK' AND a.status='DONE'
);

DROP INDEX one_active_plan;
CREATE UNIQUE INDEX one_active_plan ON user_plans(user_id,direction_id)
    WHERE status IN ('DIAGNOSTIC','ACTIVE') AND NOT demo_history;

ALTER TABLE interview_ai_calls ADD COLUMN reserved_cost numeric(12,6) NOT NULL DEFAULT 0
    CHECK (reserved_cost >= 0);
CREATE INDEX interview_ai_calls_started_idx ON interview_ai_calls(started_at);
CREATE INDEX attempt_owner_recency_idx ON user_tests(user_id,started_at);
CREATE INDEX attempt_recency_idx ON user_tests(started_at);
