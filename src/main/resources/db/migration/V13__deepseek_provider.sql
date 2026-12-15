ALTER TABLE user_tests DROP CONSTRAINT user_tests_ai_mode_check;
ALTER TABLE user_tests ADD CONSTRAINT user_tests_ai_mode_check
    CHECK (ai_mode IN ('MOCK', 'OPENROUTER', 'MIXED', 'DEEPSEEK'));

ALTER TABLE interview_ai_calls DROP CONSTRAINT interview_ai_calls_mode_check;
ALTER TABLE interview_ai_calls ADD CONSTRAINT interview_ai_calls_mode_check
    CHECK (mode IN ('MOCK', 'OPENROUTER', 'DEEPSEEK'));
