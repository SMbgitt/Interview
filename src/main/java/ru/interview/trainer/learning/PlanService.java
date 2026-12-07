package ru.interview.trainer.learning;

import java.math.BigDecimal;
import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import ru.interview.trainer.assessment.AttemptData.DiagnosticResult;
import ru.interview.trainer.assessment.AttemptData.Test;
import ru.interview.trainer.learning.PlanData.*;

@Service
@Transactional(readOnly = true)
public class PlanService {
    private final PlanRepository repository;
    private final PlanProgress progress;

    PlanService(PlanRepository repository, PlanProgress progress) {
        this.repository = repository;
        this.progress = progress;
    }

    @Transactional
    public long start(long owner, long direction) {
        var existing = repository.unfinished(owner, direction);
        if (existing.isPresent()) return existing.get();
        repository.lockBank();
        var curriculum = repository.curriculum(direction).orElseThrow(PlanService::missing);
        if (curriculum.topics().isEmpty()) throw conflict("В программе ещё нет обязательных тем");
        long levelSum = curriculum.topics().stream().mapToLong(Topic::levels).sum();
        if (levelSum > Integer.MAX_VALUE) throw conflict("Суммарный вес тем превышает допустимый целевой уровень");
        var inserted = repository.insert(owner, direction, (int) levelSum, curriculum);
        if (inserted.isPresent()) {
            repository.initialize(inserted.get(), curriculum);
            return inserted.get();
        }
        return repository.unfinished(owner, direction)
                .orElseThrow(() -> conflict("Для направления уже существует незавершённый план"));
    }

    public Summary find(long owner, long id) { return summarize(require(owner, id, false)); }

    public List<Summary> list(long owner) {
        var statuses = repository.statusesForOwner(owner);
        var finals = repository.finalScoresForOwner(owner);
        var scores = repository.scoresForOwner(owner);
        return repository.list(owner).stream().map(plan -> new Summary(plan,
                progress.calculate(plan.curriculum(),statuses.getOrDefault(plan.id(),java.util.Map.of()),
                        scores.getOrDefault(plan.id(),java.util.Map.of())),
                finals.get(plan.id()))).toList();
    }

    private Summary summarize(Plan plan) {
        var rows = progress.calculate(plan.curriculum(), repository.statuses(plan.id()), repository.scores(plan.id()));
        var finalScore = plan.finalAttemptId() == null ? null : repository.finalScore(plan.finalAttemptId());
        return new Summary(plan, rows, finalScore);
    }

    /** Authorizes an attempt on both the preview and write paths. Write callers hold the plan lock. */
    @Transactional
    public Plan authorize(long owner, long id, Test test, boolean lock) {
        var plan = require(owner, id, lock);
        if (plan.demoHistory()) throw forbidden("Демонстрационная история доступна только для просмотра");
        if (test.directionId() != plan.directionId()) throw forbidden("Тест относится к другой программе");
        var rows = progress.calculate(plan.curriculum(), repository.statuses(id), java.util.Map.of());
        switch (test.type()) {
            case "DIAGNOSTIC" -> {
                if (!"DIAGNOSTIC".equals(plan.status())) throw forbidden("Входная диагностика плана уже завершена");
            }
            case "PRACTICE" -> {
                if ("DIAGNOSTIC".equals(plan.status())) throw forbidden("Сначала завершите входную диагностику");
            }
            case "TOPIC_INTERVIEW" -> {
                if ("DIAGNOSTIC".equals(plan.status()) || rows.topics().stream()
                        .noneMatch(row -> row.topic().id() == test.targetId() && row.accessible())) {
                    throw forbidden("Сначала подтвердите освоение предыдущих тем");
                }
            }
            case "MOCK" -> {
                if (!"ACTIVE".equals(plan.status())) throw forbidden("Пробное собеседование доступно в активном плане");
            }
            case "FINAL" -> {
                if (!"ACTIVE".equals(plan.status()) || !rows.allMastered()) {
                    throw forbidden("Для итогового собеседования освойте все обязательные темы");
                }
            }
            default -> throw forbidden("Режим теста недоступен");
        }
        return plan;
    }

    @Transactional
    public void beginTopic(long plan, Test test) {
        if ("TOPIC_INTERVIEW".equals(test.type())) repository.beginTopic(plan, test.targetId());
    }

    @Transactional
    public void recordResult(long owner, long planId, long attempt, Test test, DiagnosticResult diagnostic,
                             BigDecimal score, int threshold) {
        // A second attempt can finish in parallel. The plan lock makes progress updates monotonic.
        var plan = require(owner, planId, true);
        if (plan.demoHistory()) return;
        if (test.directionId() != plan.directionId()) throw forbidden("Тест относится к другой программе");
        if (test.diagnostic() && "DIAGNOSTIC".equals(plan.status())) {
            if (diagnostic == null) throw new IllegalStateException("Нет зафиксированного результата диагностики");
            var passed = diagnostic.topics().stream().filter(row -> row.mastered())
                    .map(row -> row.topic().id()).collect(java.util.stream.Collectors.toSet());
            int initial = 0;
            for (Topic topic : plan.curriculum().topics()) {
                if (passed.contains(topic.id())) {
                    repository.masterTopic(planId, topic.id(), Status.DIAGNOSTIC_PASSED, attempt, topic.levels());
                    initial += topic.levels();
                }
            }
            if (initial != diagnostic.initialLevel()) throw new IllegalStateException("Диагностика не соответствует составу плана");
            repository.activate(planId, initial);
        } else if ("ACTIVE".equals(plan.status()) && score.compareTo(BigDecimal.valueOf(threshold)) >= 0) {
            if ("TOPIC_INTERVIEW".equals(test.type())) {
                var topic = plan.curriculum().topics().stream().filter(row -> row.id() == test.targetId())
                        .findFirst().orElseThrow();
                repository.masterTopic(planId, topic.id(), Status.COMPLETED, attempt, topic.levels());
            } else if ("FINAL".equals(test.type())
                    && progress.calculate(plan.curriculum(), repository.statuses(planId), java.util.Map.of()).allMastered()) {
                repository.complete(planId, attempt);
            }
        }
    }

    private Plan require(long owner, long id, boolean lock) {
        return repository.find(id, owner, lock).orElseThrow(PlanService::missing);
    }

    private static ResponseStatusException missing() { return new ResponseStatusException(HttpStatus.NOT_FOUND); }
    private static ResponseStatusException conflict(String message) { return new ResponseStatusException(HttpStatus.CONFLICT, message); }
    private static ResponseStatusException forbidden(String message) { return new ResponseStatusException(HttpStatus.FORBIDDEN, message); }
}
