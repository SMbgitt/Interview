ALTER TABLE session_answers
    ADD COLUMN clarification_closed boolean NOT NULL DEFAULT false,
    ADD COLUMN evaluation_detail jsonb,
    ADD COLUMN evaluated_at timestamptz,
    ADD COLUMN ai_error text,
    ADD CONSTRAINT session_attempt_identity UNIQUE (id, user_test_id);

CREATE TABLE interview_clarifications (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    session_answer_id bigint NOT NULL REFERENCES session_answers(id),
    position integer NOT NULL CHECK (position > 0),
    question text NOT NULL,
    answer text,
    UNIQUE (session_answer_id, position)
);

CREATE TABLE interview_ai_calls (
    id uuid PRIMARY KEY,
    user_test_id bigint NOT NULL REFERENCES user_tests(id),
    session_answer_id bigint NOT NULL,
    operation text NOT NULL CHECK (operation IN ('INTERVIEW','EVALUATE')),
    mode text NOT NULL CHECK (mode IN ('MOCK','OPENROUTER')),
    model text NOT NULL,
    prompt_version text NOT NULL,
    status text NOT NULL CHECK (status IN ('RUNNING','DONE','ERROR')),
    expires_at timestamptz NOT NULL,
    started_at timestamptz NOT NULL DEFAULT now(),
    finished_at timestamptz,
    input_tokens integer,
    output_tokens integer,
    cost numeric,
    error_code text,
    FOREIGN KEY (session_answer_id, user_test_id) REFERENCES session_answers(id, user_test_id)
);
CREATE INDEX interview_ai_calls_attempt_idx ON interview_ai_calls(user_test_id);
CREATE UNIQUE INDEX interview_one_running_call ON interview_ai_calls(user_test_id) WHERE status = 'RUNNING';
