ALTER TABLE user_tests
    ADD COLUMN attempt_context jsonb,
    ADD COLUMN request_key uuid,
    ADD COLUMN final_score numeric(5,2) CHECK (final_score BETWEEN 0 AND 100),
    ADD CONSTRAINT attempt_request_unique UNIQUE (user_id, request_key);

ALTER TABLE session_answers
    ALTER COLUMN position DROP NOT NULL,
    ADD COLUMN answered_at timestamptz,
    ADD CONSTRAINT answered_question_was_issued CHECK (answered_at IS NULL OR position IS NOT NULL);

-- Reserve every snapshot option, including distractors, against deletion or reassignment.
CREATE TABLE attempt_question_options (
    session_answer_id bigint NOT NULL,
    question_id bigint NOT NULL,
    question_answer_id bigint NOT NULL,
    PRIMARY KEY (session_answer_id, question_answer_id),
    FOREIGN KEY (session_answer_id, question_id) REFERENCES session_answers(id, question_id),
    FOREIGN KEY (question_answer_id, question_id) REFERENCES question_answers(id, question_id)
);
CREATE INDEX attempt_option_reference_idx ON attempt_question_options(question_answer_id, question_id);
