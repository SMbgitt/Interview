package ru.interview.trainer.admin;

import java.util.List;
import java.util.function.Supplier;

import ru.interview.trainer.assessment.AssessmentTest;
import ru.interview.trainer.assessment.Question;
import ru.interview.trainer.assessment.QuestionAnswer;
import ru.interview.trainer.assessment.QuestionType;
import ru.interview.trainer.catalog.Chapter;
import ru.interview.trainer.catalog.Direction;
import ru.interview.trainer.catalog.Material;
import ru.interview.trainer.catalog.Qualification;
import ru.interview.trainer.catalog.Topic;
import ru.interview.trainer.review.Review;

public enum AdminSection {

    LEVELS("levels", "Квалификации", Qualification.class, Qualification::new, "name",
            Field.text("name", "Название"), Field.number("rank", "Ранг", 0, Integer.MAX_VALUE)),
    DIRECTIONS("directions", "Направления", Direction.class, Direction::new, "name",
            Field.text("name", "Название"), Field.note("description", "Описание", false),
            Field.reference("levelId", "Квалификация", LEVELS)),
    CHAPTERS("chapters", "Разделы", Chapter.class, Chapter::new, "name",
            Field.text("name", "Название"), Field.reference("directionId", "Направление", DIRECTIONS),
            Field.number("sortOrder", "Порядок в направлении", 1, Integer.MAX_VALUE)),
    TOPICS("topics", "Темы", Topic.class, Topic::new, "name",
            Field.text("name", "Название"), Field.reference("chapterId", "Раздел", CHAPTERS),
            Field.note("description", "Описание", false),
            Field.number("sortOrder", "Порядок в разделе", 1, Integer.MAX_VALUE),
            Field.number("levelAmount", "Значение темы для прогресса", 1, Integer.MAX_VALUE)),
    MATERIALS("materials", "Учебные материалы", Material.class, Material::new, "title",
            Field.text("title", "Название"), Field.reference("topicId", "Тема", TOPICS),
            Field.special("content", "Текст материала", Kind.MATERIAL)),
    TESTS("tests", "Тесты", AssessmentTest.class, AssessmentTest::new, "title",
            Field.text("title", "Название"), Field.special("target", "Цель", Kind.TARGET),
            Field.choice("testType", "Режим теста",
                    new Option("DIAGNOSTIC", "Диагностика"), new Option("PRACTICE", "Тренировка"),
                    new Option("TOPIC_INTERVIEW", "Тематическое собеседование"),
                    new Option("MOCK", "Пробное собеседование"), new Option("FINAL", "Итоговое собеседование"))),
    QUESTION_TYPES("question-types", "Типы вопросов", QuestionType.class, QuestionType::new, "name",
            Field.text("name", "Название"),
            Field.choice("questionType", "Код типа",
                    new Option("SINGLE", "Один вариант"), new Option("MULTIPLE", "Несколько вариантов"),
                    new Option("OPEN", "Открытый ответ"))),
    QUESTIONS("questions", "Вопросы", Question.class, Question::new, "text",
            Field.note("text", "Вопрос", true), Field.reference("testId", "Тест", TESTS),
            Field.reference("topicId", "Тема", TOPICS), Field.reference("questionTypeId", "Тип", QUESTION_TYPES),
            Field.number("difficulty", "Сложность", 1, 3),
            Field.note("referenceAnswer", "Эталонный ответ", false),
            Field.note("evaluationCriteria", "Критерии оценивания", false),
            Field.note("hint", "Подсказка", false), Field.flag("archived", "Архив")),
    ANSWERS("answers", "Варианты ответов", QuestionAnswer.class, QuestionAnswer::new, "text",
            Field.reference("questionId", "Вопрос", QUESTIONS), Field.note("text", "Ответ", true),
            Field.flag("correct", "Правильный вариант"), Field.flag("archived", "Архив")),
    REVIEWS("reviews", "Отзывы", Review.class, null, "comment");

    public enum Kind {
        TEXT, NOTE, NUMBER, CHOICE, REFERENCE, FLAG, MATERIAL, TARGET
    }

    private final String path;
    private final String title;
    private final Class<?> entity;
    private final Supplier<?> factory;
    private final String labelProperty;
    private final List<Field> fields;

    AdminSection(String path, String title, Class<?> entity, Supplier<?> factory,
                 String labelProperty, Field... fields) {
        this.path = path;
        this.title = title;
        this.entity = entity;
        this.factory = factory;
        this.labelProperty = labelProperty;
        this.fields = List.of(fields);
    }

    public String getPath() {
        return path;
    }

    public String getTitle() {
        return title;
    }

    public List<Field> getFields() {
        return fields;
    }

    public boolean isEditable() {
        return factory != null;
    }

    Class<?> entity() {
        return entity;
    }

    String labelProperty() {
        return labelProperty;
    }

    Object newEntity() {
        return factory.get();
    }

    public record Option(String value, String label) {
    }

    public record Field(String name, String label, Kind kind, boolean required, int min, int max,
                        AdminSection reference, List<Option> choices) {

        static Field text(String name, String label) {
            return new Field(name, label, Kind.TEXT, true, 0, 160, null, List.of());
        }

        static Field note(String name, String label, boolean required) {
            return new Field(name, label, Kind.NOTE, required, 0, 4_000, null, List.of());
        }

        static Field number(String name, String label, int min, int max) {
            return new Field(name, label, Kind.NUMBER, true, min, max, null, List.of());
        }

        static Field choice(String name, String label, Option... options) {
            return new Field(name, label, Kind.CHOICE, true, 0, 0, null, List.of(options));
        }

        static Field reference(String name, String label, AdminSection section) {
            return new Field(name, label, Kind.REFERENCE, true, 0, 0, section, List.of());
        }

        static Field flag(String name, String label) {
            return new Field(name, label, Kind.FLAG, false, 0, 0, null, List.of());
        }

        static Field special(String name, String label, Kind kind) {
            return new Field(name, label, kind, true, 0, 0, null, List.of());
        }
    }
}
