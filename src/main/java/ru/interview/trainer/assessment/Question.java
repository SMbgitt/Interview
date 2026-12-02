package ru.interview.trainer.assessment;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "questions")
public class Question {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "text")
    private String text;

    @Column(name = "test_id")
    private Long testId;

    @Column(name = "topic_id")
    private Long topicId;

    @Column(name = "question_type_id")
    private Long questionTypeId;

    @Column(name = "difficulty")
    private Integer difficulty;

    @Column(name = "reference_answer")
    private String referenceAnswer;

    @Column(name = "evaluation_criteria")
    private String evaluationCriteria;

    @Column(name = "hint")
    private String hint;

    @Column(name = "archived")
    private Boolean archived = false;

    @Column(name = "ai_generated")
    private Boolean aiGenerated = false;

    public Long getId() {
        return id;
    }

}
