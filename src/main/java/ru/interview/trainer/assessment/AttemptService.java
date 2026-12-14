package ru.interview.trainer.assessment;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import ru.interview.trainer.assessment.AttemptData.*;
import ru.interview.trainer.learning.PlanService;
import ru.interview.trainer.ai.AiSettings;
import ru.interview.trainer.learning.PlanData.Plan;

@Service
@Transactional(readOnly = true)
public class AttemptService {
    private static final int MINIMUM_DIAGNOSTIC_SIZE = 10;
    private final AttemptRepository repository;
    private final QuestionSelectionStrategy selection;
    private final ProgressCalculationStrategy progress;
    private final Map<String, ScoringStrategy> strategies;
    private final int budget;
    private final int threshold;
    private final int minimumEvidence;
    private final int minimumTopicQuestions;
    private final PlanService plans;
    private final InterviewHistory interviewHistory;
    private final AiSettings aiSettings;
    private final InterviewQuota quota;

    public AttemptService(AttemptRepository repository, QuestionSelectionStrategy selection,
                          ProgressCalculationStrategy progress, List<ScoringStrategy> strategies, PlanService plans,
                          InterviewHistory interviewHistory, AiSettings aiSettings, InterviewQuota quota,
                          @Value("${assessment.diagnostic.budget:12}") int budget,
                          @Value("${assessment.pass-threshold:80}") int threshold,
                          @Value("${assessment.diagnostic.minimum-evidence:2}") int minimumEvidence,
                          @Value("${assessment.topic-interview.minimum-questions:2}") int minimumTopicQuestions) {
        if (budget < MINIMUM_DIAGNOSTIC_SIZE || budget > 15 || threshold < 0 || threshold > 100
                || minimumEvidence < 2 || minimumEvidence > 3 || minimumTopicQuestions < 1) {
            throw new IllegalArgumentException("Проверьте параметры оценивания");
        }
        this.repository = repository;
        this.selection = selection;
        this.progress = progress;
        this.strategies = strategies.stream().collect(Collectors.toUnmodifiableMap(ScoringStrategy::version, Function.identity()));
        this.budget = budget;
        this.threshold = threshold;
        this.minimumEvidence = minimumEvidence;
        this.minimumTopicQuestions = minimumTopicQuestions;
        this.plans = plans;
        this.interviewHistory = interviewHistory;
        this.aiSettings = aiSettings;
        this.quota = quota;
    }

    public List<Test> tests(long direction) {
        return repository.tests(direction).stream().filter(test -> test.standalone() && !test.mockInterview()).toList();
    }
    public List<Test> textInterviews() { return repository.textInterviews(); }
    public List<Test> planTests(long owner, long plan) { return repository.tests(plans.find(owner, plan).plan().directionId()); }
    public java.util.Optional<Attempt> latestInProgress(long owner, long plan) {
        return repository.latestInProgress(owner, plan, aiSettings.mode().name());
    }
    public List<Attempt> history(long owner) { return repository.history(owner); }
    public List<Attempt> history(long owner, Long plan) {
        if (plan == null) return history(owner);
        plans.find(owner, plan);
        return repository.history(owner, plan);
    }
    public Test preview(long owner, long id, Long plan) {
        Test test = repository.test(id).orElseThrow(AttemptService::missing);
        if (plan != null) plans.authorize(owner, plan, test, false);
        else if (!test.standalone()) throw forbiddenPlan();
        return test;
    }

    @Transactional
    public long start(long owner, long testId, UUID key) {
        return start(owner, testId, key, null);
    }

    @Transactional
    public long start(long owner, long testId, UUID key, Long planId) {
        var existing = repository.byKey(owner, key);
        if (existing.isPresent()) return reused(existing.get(), testId, planId);
        repository.lockBank();
        existing = repository.byKey(owner, key);
        if (existing.isPresent()) return reused(existing.get(), testId, planId);
        Test test = repository.test(testId).orElseThrow(AttemptService::missing);
        Plan plan = planId == null ? null : plans.authorize(owner, planId, test, true);
        if (plan == null && !test.standalone()) throw forbiddenPlan();
        if (plan != null && test.diagnostic()) {
            var active = repository.activeDiagnostic(planId, owner);
            if (active.isPresent()) return active.get();
        }
        List<Topic> curriculum = plan == null ? repository.topics(test.directionId())
                : plan.curriculum().topics().stream().map(topic -> new Topic(topic.id(), topic.name(), topic.levels(), 0)).toList();
        Set<Long> included = curriculum.stream().map(Topic::id).collect(Collectors.toSet());
        var bank = repository.bank(test).stream().filter(question -> included.contains(question.snapshot().topicId()))
                .filter(question -> plan != null || !test.mockInterview() || question.snapshot().open())
                .filter(question -> eligible(question.snapshot(), test.diagnostic())).toList();
        if (bank.isEmpty()) throw conflict("В тесте пока нет готовых вопросов");
        if (test.diagnostic() && bank.size() < MINIMUM_DIAGNOSTIC_SIZE) {
            throw conflict("Для диагностики нужно минимум 10 готовых закрытых вопросов");
        }
        var maximums = bank.stream().collect(Collectors.toMap(item -> item.snapshot().topicId(),
                item -> item.snapshot().difficulty(), Math::max));
        if ("TOPIC_INTERVIEW".equals(test.type()) && bank.size() < minimumTopicQuestions) {
            throw conflict("Для тематической проверки недостаточно готовых вопросов");
        }
        if ("FINAL".equals(test.type()) && !maximums.keySet().containsAll(included)) {
            throw conflict("Банк итогового собеседования пока не покрывает все темы плана");
        }
        var topics = curriculum.stream()
                .filter(topic -> test.diagnostic() || "MOCK".equals(test.type()) || maximums.containsKey(topic.id()))
                .map(topic -> new Topic(topic.id(), topic.name(), topic.levels(), maximums.getOrDefault(topic.id(), 0))).toList();
        int limit = test.diagnostic()
                ? (int) Math.min(bank.size(), Math.max(budget, (long) topics.size() * minimumEvidence))
                : bank.size();
        var program = plan == null ? repository.program(test.directionId())
                : new Program(plan.curriculum().direction(), plan.curriculum().qualification());
        var context = new Context(test, topics, limit, threshold, minimumEvidence, program);
        int evaluations = (int) bank.stream().filter(question -> question.snapshot().open()).count();
        if (evaluations > aiSettings.maxRequests()) throw conflict("Лимита не хватит на обязательные открытые ответы");
        quota.checkStart(owner, evaluations, aiSettings.mode());
        var inserted = repository.insert(owner, key, WeightedScoring.VERSION, context, planId,
                evaluations == 0 ? null : aiSettings.mode().name());
        if (inserted.isEmpty()) return reused(repository.byKey(owner, key).orElseThrow(), testId, planId);
        long id = inserted.get();
        bank.forEach(question -> repository.reserve(id, question));
        issueNext(context, repository.items(id), 1);
        if (planId != null && (evaluations == 0 || aiSettings.mode() != AiSettings.Mode.MOCK)) {
            plans.beginTopic(planId, test);
        }
        return id;
    }

    private static ResponseStatusException forbiddenPlan() {
        return new ResponseStatusException(HttpStatus.FORBIDDEN, "Этот тест запускается из индивидуального плана");
    }

    private static long reused(Attempt attempt, long testId, Long plan) {
        if (attempt.context().test().id() != testId || !Objects.equals(attempt.planId(), plan))
            throw conflict("Ключ запуска уже использован для другого теста или плана");
        return attempt.id();
    }

    private static boolean eligible(QuestionSnapshot q, boolean diagnostic) {
        if (q.open()) {
            return !diagnostic && q.reference() != null && !q.reference().isBlank()
                    && q.criteria() != null && !q.criteria().isBlank() && q.options().isEmpty();
        }
        long correct = q.options().stream().filter(Option::correct).count();
        return q.options().size() >= 2 && ("SINGLE".equals(q.type()) ? correct == 1 : correct > 0);
    }

    public View view(long owner, long id) {
        var attempt = find(owner, id, false);
        var items = repository.items(id);
        var question = items.stream().filter(item -> item.position() != null && !item.answered()).findFirst()
                .map(item -> new Prompt(item.id(), item.position(), item.snapshot().text(), item.snapshot().type(),
                        item.snapshot().options().stream().map(o -> new Choice(o.id(), o.text())).toList(),
                        allowsHint(attempt) ? item.snapshot().hint() : null)).orElse(null);
        return new View(attempt, question, items.stream().filter(Item::answered).count(),
                items.stream().anyMatch(item -> item.answered() && item.score() == null));
    }

    static boolean allowsHint(Attempt attempt) {
        return "MOCK".equals(attempt.context().test().type()) || "PRACTICE".equals(attempt.context().test().type());
    }

    @Transactional
    public boolean finishWhenReady(long owner, long id) {
        var attempt = find(owner, id, true);
        if ("COMPLETED".equals(attempt.status())) return true;
        var items = repository.items(id).stream().filter(item -> item.position() != null).toList();
        return "IN_PROGRESS".equals(attempt.status()) && items.size() == attempt.context().budget()
                && items.stream().allMatch(item -> item.answered() && item.score() != null) && finish(owner, id);
    }

    @Transactional
    public void answer(long owner, long id, long itemId, List<Long> choices, String submitted) {
        var attempt = find(owner, id, true);
        if (!"IN_PROGRESS".equals(attempt.status())) return;
        var items = repository.items(id);
        var item = items.stream().filter(row -> row.id() == itemId && row.position() != null).findFirst()
                .orElseThrow(AttemptService::missing);
        if (item.answered()) return;

        var q = item.snapshot();
        Set<Long> selected = Set.copyOf(choices);
        String answer = submitted == null ? "" : submitted.strip();
        ScoringStrategy.Grade grade = null;
        if (q.open()) {
            if (!selected.isEmpty() || answer.isBlank() || answer.length() > 4000) {
                throw bad("Введите ответ длиной от 1 до 4000 символов");
            }
        } else {
            var allowed = q.options().stream().map(Option::id).collect(Collectors.toSet());
            if (!answer.isEmpty() || selected.isEmpty() || !allowed.containsAll(selected)
                    || ("SINGLE".equals(q.type()) && selected.size() != 1)) {
                throw bad("Выберите допустимые варианты ответа");
            }
            var correct = q.options().stream().filter(Option::correct).map(Option::id).collect(Collectors.toSet());
            grade = scoring(attempt).closed(selected, correct);
        }
        repository.answer(item, q.open() ? answer : null, selected, grade);
        if (item.position() < attempt.context().budget()) {
            issueNext(attempt.context(), repository.items(id), item.position() + 1);
        }
    }

    private void issueNext(Context context, List<Item> items, int position) {
        repository.issue(selection.next(items, context.test().diagnostic()).id(), position);
    }

    @Transactional
    public boolean finish(long owner, long id) {
        var attempt = find(owner, id, true);
        if ("COMPLETED".equals(attempt.status())) return true;
        if (!"IN_PROGRESS".equals(attempt.status())) throw conflict("Попытку нельзя завершить");
        var items = repository.items(id).stream().filter(item -> item.position() != null).toList();
        if (items.isEmpty() || items.size() != attempt.context().budget() || items.stream().anyMatch(item -> !item.answered())) {
            throw conflict("Сначала ответьте на все вопросы");
        }
        if (items.stream().anyMatch(item -> item.score() == null)) return false;
        int correct = (int) items.stream().filter(item -> item.correctness().compareTo(BigDecimal.valueOf(100)) == 0).count();
        var weighted = items.stream().map(item -> new ScoringStrategy.Weighted(item.score(), item.snapshot().difficulty())).toList();
        var scoring = scoring(attempt);
        DiagnosticResult diagnostic = null;
        if (attempt.context().test().diagnostic()) {
            var topics = progress.topics(attempt.context(), items, scoring);
            long initial = topics.stream().filter(TopicResult::mastered).mapToLong(row -> row.topic().levels()).sum();
            diagnostic = new DiagnosticResult(topics, initial);
        }
        var score = scoring.total(weighted);
        repository.complete(id, correct, score, diagnostic);
        if (attempt.planId() != null && !interviewHistory.demonstration(attempt)) {
            plans.recordResult(owner, attempt.planId(), id, attempt.context().test(), diagnostic, score, attempt.context().threshold());
        }
        return true;
    }

    public Result result(long owner, long id) {
        var attempt = find(owner, id, false);
        if (!"COMPLETED".equals(attempt.status())) throw conflict("Попытка ещё не завершена");
        var items = repository.items(id).stream()
                .filter(item -> item.position() != null && item.answered()).toList();
        var diagnostic = attempt.diagnosticResult();
        var topics = diagnostic == null ? progress.topics(attempt.context(), items, scoring(attempt)) : diagnostic.topics();
        boolean showKey = !interviewHistory.demonstration(attempt);
        List<Feedback> feedback = new ArrayList<>();
        for (var item : items) {
            var q = item.snapshot();
            var chosen = repository.selected(item.id());
            feedback.add(new Feedback(item.position(), q.text(),
                    q.options().stream().filter(option -> chosen.contains(option.id())).map(Option::text).toList(),
                    showKey ? q.options().stream().filter(Option::correct).map(Option::text).toList() : List.of(),
                    item.answer(), item.score(), item.correctness(), item.depth(),
                    showKey ? q.reference() : null, showKey ? q.criteria() : null,
                    q.open() ? interviewHistory.detail(item.id()) : null,
                    q.open() ? interviewHistory.transcript(item.id()) : List.of()));
        }
        var openItems = items.stream().filter(item -> item.snapshot().open()
                && item.correctness() != null && item.depth() != null).toList();
        var strategy = scoring(attempt);
        var metrics = !attempt.context().test().mockInterview() || openItems.isEmpty() ? null : new InterviewMetrics(
                strategy.total(openItems.stream().map(item -> new ScoringStrategy.Weighted(
                        item.correctness(),item.snapshot().difficulty())).toList()),
                strategy.total(openItems.stream().map(item -> new ScoringStrategy.Weighted(
                        item.depth(),item.snapshot().difficulty())).toList()),openItems.size(),!showKey);
        return new Result(attempt, topics, diagnostic == null ? 0 : diagnostic.initialLevel(), feedback, metrics);
    }

    private Attempt find(long owner, long id, boolean lock) {
        return repository.find(id, owner, lock).orElseThrow(AttemptService::missing);
    }

    ScoringStrategy scoring(Attempt attempt) {
        var strategy = strategies.get(attempt.version());
        if (strategy == null) throw new IllegalStateException("Нет стратегии " + attempt.version());
        return strategy;
    }

    private static ResponseStatusException missing() { return new ResponseStatusException(HttpStatus.NOT_FOUND); }
    private static ResponseStatusException conflict(String message) { return new ResponseStatusException(HttpStatus.CONFLICT, message); }
    private static ResponseStatusException bad(String message) { return new ResponseStatusException(HttpStatus.BAD_REQUEST, message); }

    public record View(Attempt attempt, Prompt question, long answered, boolean awaitingEvaluation) {}
}
