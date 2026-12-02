-- Archive used content without changing the historical references.
ALTER TABLE questions
    ADD COLUMN archived boolean NOT NULL DEFAULT false,
    ADD COLUMN ai_generated boolean NOT NULL DEFAULT false;

ALTER TABLE question_answers
    ADD COLUMN archived boolean NOT NULL DEFAULT false;

INSERT INTO question_types (name, question_type)
VALUES ('Один вариант', 'SINGLE'),
       ('Несколько вариантов', 'MULTIPLE'),
       ('Открытый ответ', 'OPEN')
ON CONFLICT (question_type) DO NOTHING;
