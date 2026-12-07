ALTER TABLE user_tests ADD CONSTRAINT progress_attempt_plan_unique UNIQUE (id,user_plan_id);

CREATE TABLE plan_progress_events (
    user_plan_id bigint NOT NULL,
    topic_id bigint NOT NULL,
    user_test_id bigint NOT NULL,
    event_type text NOT NULL CHECK (event_type IN ('DIAGNOSTIC_PASSED','COMPLETED')),
    earned_levels integer NOT NULL CHECK (earned_levels > 0),
    occurred_at timestamptz NOT NULL,
    PRIMARY KEY (user_plan_id,topic_id),
    FOREIGN KEY (user_plan_id,topic_id) REFERENCES user_topic_progress(user_plan_id,topic_id),
    FOREIGN KEY (user_test_id,user_plan_id) REFERENCES user_tests(id,user_plan_id)
);

CREATE INDEX attempt_owner_completed_idx ON user_tests (user_id,completed_at DESC,id DESC)
    WHERE status='COMPLETED';
CREATE INDEX review_target_recent_idx ON user_review (target_type,target_id,created_at DESC,id DESC);
