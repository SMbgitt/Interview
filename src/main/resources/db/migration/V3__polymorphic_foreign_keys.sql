-- Keep target_type and target_id as the writable polymorphic reference.
-- Each row populates only the generated column for its target type.
-- Native foreign keys enforce integrity across concurrent transactions and TRUNCATE.

ALTER TABLE tests
    ADD COLUMN target_direction_id bigint GENERATED ALWAYS AS
        (CASE WHEN target_type = 'DIRECTION' THEN target_id END) STORED,
    ADD CONSTRAINT test_target_direction_fk FOREIGN KEY (target_direction_id) REFERENCES directions(id),
    ADD COLUMN target_chapter_id bigint GENERATED ALWAYS AS
        (CASE WHEN target_type = 'CHAPTER' THEN target_id END) STORED,
    ADD CONSTRAINT test_target_chapter_fk FOREIGN KEY (target_chapter_id) REFERENCES chapters(id),
    ADD COLUMN target_topic_id bigint GENERATED ALWAYS AS
        (CASE WHEN target_type = 'TOPIC' THEN target_id END) STORED,
    ADD CONSTRAINT test_target_topic_fk FOREIGN KEY (target_topic_id) REFERENCES topics(id);

CREATE INDEX test_target_direction_fk_idx ON tests (target_direction_id) WHERE target_direction_id IS NOT NULL;
CREATE INDEX test_target_chapter_fk_idx ON tests (target_chapter_id) WHERE target_chapter_id IS NOT NULL;
CREATE INDEX test_target_topic_fk_idx ON tests (target_topic_id) WHERE target_topic_id IS NOT NULL;

ALTER TABLE user_review
    ADD COLUMN target_direction_id bigint GENERATED ALWAYS AS
        (CASE WHEN target_type = 'DIRECTION' THEN target_id END) STORED,
    ADD CONSTRAINT review_target_direction_fk FOREIGN KEY (target_direction_id) REFERENCES directions(id),
    ADD COLUMN target_chapter_id bigint GENERATED ALWAYS AS
        (CASE WHEN target_type = 'CHAPTER' THEN target_id END) STORED,
    ADD CONSTRAINT review_target_chapter_fk FOREIGN KEY (target_chapter_id) REFERENCES chapters(id),
    ADD COLUMN target_topic_id bigint GENERATED ALWAYS AS
        (CASE WHEN target_type = 'TOPIC' THEN target_id END) STORED,
    ADD CONSTRAINT review_target_topic_fk FOREIGN KEY (target_topic_id) REFERENCES topics(id),
    ADD COLUMN target_test_id bigint GENERATED ALWAYS AS
        (CASE WHEN target_type = 'TEST' THEN target_id END) STORED,
    ADD CONSTRAINT review_target_test_fk FOREIGN KEY (target_test_id) REFERENCES tests(id),
    ADD COLUMN target_user_plan_id bigint GENERATED ALWAYS AS
        (CASE WHEN target_type = 'USER_PLAN' THEN target_id END) STORED,
    ADD CONSTRAINT review_target_user_plan_fk FOREIGN KEY (target_user_plan_id) REFERENCES user_plans(id);

CREATE INDEX review_target_direction_fk_idx ON user_review (target_direction_id) WHERE target_direction_id IS NOT NULL;
CREATE INDEX review_target_chapter_fk_idx ON user_review (target_chapter_id) WHERE target_chapter_id IS NOT NULL;
CREATE INDEX review_target_topic_fk_idx ON user_review (target_topic_id) WHERE target_topic_id IS NOT NULL;
CREATE INDEX review_target_test_fk_idx ON user_review (target_test_id) WHERE target_test_id IS NOT NULL;
CREATE INDEX review_target_user_plan_fk_idx ON user_review (target_user_plan_id) WHERE target_user_plan_id IS NOT NULL;

DROP TRIGGER tests_target_check ON tests;
DROP TRIGGER reviews_target_check ON user_review;
DROP TRIGGER direction_target_delete ON directions;
DROP TRIGGER chapter_target_delete ON chapters;
DROP TRIGGER topic_target_delete ON topics;
DROP TRIGGER test_target_delete ON tests;
DROP TRIGGER plan_target_delete ON user_plans;
DROP FUNCTION validate_target();
DROP FUNCTION restrict_target_delete();
