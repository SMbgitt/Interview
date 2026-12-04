ALTER TABLE user_plans
    ADD COLUMN curriculum jsonb,
    ADD COLUMN completed_at timestamptz,
    ADD COLUMN final_attempt_id bigint,
    ADD CONSTRAINT snapshotted_plan_completion CHECK (
        curriculum IS NULL OR (status = 'COMPLETED') = (completed_at IS NOT NULL AND final_attempt_id IS NOT NULL)
    );

ALTER TABLE user_tests ADD CONSTRAINT attempt_plan_identity UNIQUE (id, user_plan_id);
ALTER TABLE user_plans ADD CONSTRAINT plan_final_attempt_fk
    FOREIGN KEY (final_attempt_id, id) REFERENCES user_tests (id, user_plan_id);

CREATE INDEX plan_attempt_history_idx ON user_tests (user_plan_id, completed_at DESC, id DESC)
    WHERE user_plan_id IS NOT NULL;
