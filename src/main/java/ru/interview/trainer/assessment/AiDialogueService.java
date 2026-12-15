package ru.interview.trainer.assessment;

import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;
import ru.interview.trainer.ai.AiFailure;
import ru.interview.trainer.ai.AiPrompts;
import ru.interview.trainer.ai.AiReply;
import ru.interview.trainer.ai.AiSettings;
import ru.interview.trainer.ai.AiLimits;
import ru.interview.trainer.ai.InterviewProvider;
import ru.interview.trainer.assessment.AttemptData.Attempt;
import ru.interview.trainer.assessment.AttemptData.Item;

@Service
public class AiDialogueService {
    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger(AiDialogueService.class);
    private final AttemptRepository attempts;
    private final AttemptService assessment;
    private final InterviewHistory history;
    private final InterviewProvider interviewer;
    private final OpenAnswerEvaluator evaluator;
    private final AiSettings settings;
    private final TransactionTemplate transaction;
    private final AiLimits limits;
    private final InterviewQuota quota;
    private final Executor workers;
    private final ConcurrentHashMap<Long, UUID> queued = new ConcurrentHashMap<>();

    public AiDialogueService(AttemptRepository attempts, AttemptService assessment, InterviewHistory history,
                             InterviewProvider interviewer, OpenAnswerEvaluator evaluator, AiSettings settings,
                             TransactionTemplate transaction, AiLimits limits, InterviewQuota quota,
                             @Qualifier("interviewWorkers") Executor workers) {
        this.attempts = attempts;
        this.assessment = assessment;
        this.history = history;
        this.interviewer = interviewer;
        this.evaluator = evaluator;
        this.settings = settings;
        this.transaction = transaction;
        this.limits = limits;
        this.quota = quota;
        this.workers = workers;
    }

    public String mode() { return settings.mode().name(); }

    public Pending pending(long owner, long id) {
        var attempt = find(owner, id, false);
        if (!"IN_PROGRESS".equals(attempt.status())) return null;
        return waiting(attempts.items(id)).map(item -> {
            var turns = history.clarifications(item.id()).stream()
                    .map(row -> new Turn(row.id(), row.question(), row.answer())).toList();
            var state = history.state(item.id());
            return new Pending(item.id(), item.position(), item.snapshot().text(), item.answer(), turns,
                    queued.containsKey(id) || history.busy(id), modeMatches(attempt) && slots(id) > 0,
                    modeMatches(attempt) ? state.error() : "MODE_MISMATCH", UUID.randomUUID(),
                    AttemptService.allowsHint(attempt) ? item.snapshot().hint() : null);
        }).orElse(null);
    }

    public void answerClarification(long owner, long id, long item, long clarification, String answer) {
        String clean = answer.strip();
        if (clean.isBlank() || clean.length() > 4000) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Введите ответ длиной от 1 до 4000 символов");
        }
        transaction.executeWithoutResult(status -> {
            var attempt = find(owner, id, true);
            if (!"IN_PROGRESS".equals(attempt.status())) return;
            var waiting = waiting(attempts.items(id)).filter(row -> row.id() == item)
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
            history.answerClarification(waiting.id(), clarification, clean);
        });
    }

    public void enqueue(long owner, long id, long itemId, UUID nonce) {
        enqueue(owner, id, itemId, nonce, false);
    }

    public void enqueue(long owner, long id, long itemId, UUID nonce, boolean continueToEvaluation) {
        var state = pending(owner, id);
        if (state == null || state.item() != itemId || state.busy() || !state.canProcess()
                || state.unanswered() != null || history.exists(nonce)) return;
        if (queued.putIfAbsent(id, nonce) != null) return;
        try {
            workers.execute(() -> {
                try {
                    process(owner, id, itemId, nonce);
                    if (continueToEvaluation) {
                        var next = pending(owner, id);
                        var stateAfterCall = history.state(itemId);
                        if (next != null && next.item() == itemId && next.unanswered() == null
                                && next.canProcess() && stateAfterCall.closed() && next.error() == null) {
                            process(owner, id, itemId, next.nonce());
                        }
                    }
                } catch (RuntimeException failure) {
                    LOG.error("AI job failed. Attempt {}, request {}, type {}", id, nonce,
                            failure.getClass().getSimpleName());
                } finally {
                    queued.remove(id, nonce);
                }
            });
        } catch (RejectedExecutionException full) {
            queued.remove(id, nonce);
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Очередь ИИ занята. Ответ сохранён");
        }
    }

    /** Claims and stores work in short transactions. The provider call runs between them. */
    public void process(long owner, long id, long itemId, UUID nonce) {
        UUID call = nonce;
        for (int retry = 0; retry <= settings.maxRetries(); retry++) {
            UUID key = call;
            Job job = transaction.execute(status -> claim(owner, id, itemId, key));
            if (job == null) return;
            try {
                if (job.clarify()) {
                    AiReply<String> reply = interviewer.clarify(interviewInput(job));
                    transaction.executeWithoutResult(status -> storeClarification(owner, job, reply));
                } else {
                    var reply = evaluator.evaluate(evaluationInput(job));
                    transaction.executeWithoutResult(status -> storeEvaluation(owner, job, reply));
                }
                return;
            } catch (AiFailure failure) {
                transaction.executeWithoutResult(status -> {
                    find(owner, id, true);
                    if (history.finishCall(key, null, failure.code(), failure.usage())) {
                        history.error(itemId, failure.code());
                    }
                });
                if (!failure.retryable() || retry == settings.maxRetries()) return;
                try {
                    Thread.sleep(350L * (retry + 1));
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    return;
                }
                call = UUID.randomUUID();
            }
        }
    }

    private Job claim(long owner, long id, long itemId, UUID nonce) {
        var attempt = find(owner, id, true);
        if (!"IN_PROGRESS".equals(attempt.status()) || history.exists(nonce)) return null;
        history.expire(id);
        if (history.busy(id)) return null;
        List<Item> items = attempts.items(id);
        Item item = waiting(items).orElse(null);
        if (item == null || item.id() != itemId) return null;
        var turns = history.transcript(itemId);
        if (turns.stream().anyMatch(turn -> turn.answer() == null)) return null;
        if (!modeMatches(attempt)) {
            history.error(itemId, "MODE_MISMATCH");
            return null;
        }
        if (slots(id) <= 0) {
            history.error(itemId, "BUDGET");
            return null;
        }
        long evaluationsLeft = items.stream().filter(row -> row.snapshot().open() && row.score() == null).count();
        boolean clarify = interviewMode(attempt) && !history.state(itemId).closed()
                && turns.size() < settings.maxClarifications()
                && settings.maxRequests() - history.count(id) > evaluationsLeft;
        if (clarify && !quota.canCall(owner, settings.mode(), Math.toIntExact(evaluationsLeft) + 1)) clarify = false;
        if (!clarify && !quota.canCall(owner, settings.mode(), 1)) {
            history.error(itemId, "QUOTA");
            return null;
        }
        history.pinMode(id, mode());
        String model = settings.mode() == AiSettings.Mode.MOCK ? "local-mock"
                : (clarify ? settings.activeInterviewerModel() : settings.activeEvaluatorModel());
        if (!history.claim(nonce, id, itemId, clarify ? "INTERVIEW" : "EVALUATE", mode(),
                model, clarify ? AiPrompts.INTERVIEWER : AiPrompts.EVALUATOR,
                settings.timeout().toSeconds() + 15,
                settings.mode() == AiSettings.Mode.MOCK ? java.math.BigDecimal.ZERO : AiLimits.CALL_RESERVATION)) {
            return null;
        }
        history.error(itemId, null);
        return new Job(nonce, attempt, item, turns, clarify);
    }

    private boolean modeMatches(Attempt attempt) {
        return attempt.aiMode() == null || mode().equals(attempt.aiMode());
    }

    private int slots(long attempt) {
        return settings.maxRequests() + Math.min(limits.recoveryCalls(), history.evaluationFailures(attempt))
                - history.count(attempt);
    }

    private void storeClarification(long owner, Job job, AiReply<String> reply) {
        find(owner, job.attempt().id(), true);
        if (!history.finishCall(job.id(), reply.model(), null, reply.usage())) return;
        String question = reply.value();
        if (question == null || question.equalsIgnoreCase(job.item().snapshot().text())
                || job.turns().stream().anyMatch(turn -> turn.question().equalsIgnoreCase(question))) {
            history.closeClarifications(job.item().id());
        } else {
            history.addClarification(job.item().id(), job.turns().size() + 1, question);
        }
    }

    private void storeEvaluation(long owner, Job job, AiReply<OpenAnswerEvaluator.Evaluation> reply) {
        var attempt = find(owner, job.attempt().id(), true);
        if (!history.finishCall(job.id(), reply.model(), null, reply.usage())) return;
        var evaluation = reply.value();
        var grade = assessment.scoring(attempt).grade(evaluation.correctness(), evaluation.depth());
        history.closeClarifications(job.item().id());
        history.grade(job.item().id(), grade,
                new InterviewHistory.Detail(mode(), reply.model(), reply.promptVersion(), evaluation));
        assessment.finishWhenReady(owner, job.attempt().id());
    }

    private InterviewProvider.Input interviewInput(Job job) {
        var context = job.attempt().context();
        String topic = context.topics().stream().filter(row -> row.id() == job.item().snapshot().topicId())
                .map(AttemptData.Topic::name).findFirst().orElse("");
        return new InterviewProvider.Input(program(job).direction(), topic, job.item().snapshot().text(),
                job.item().answer(), job.turns());
    }

    private OpenAnswerEvaluator.Input evaluationInput(Job job) {
        var q = job.item().snapshot();
        var program = program(job);
        return new OpenAnswerEvaluator.Input(program.direction(), program.qualification(), q.difficulty(),
                q.text(), q.reference(), q.criteria(), job.item().answer(), job.turns());
    }

    private AttemptData.Program program(Job job) {
        var context = job.attempt().context();
        return Objects.requireNonNullElseGet(context.program(), () -> attempts.program(context.test().directionId()));
    }

    private static boolean interviewMode(Attempt attempt) {
        return switch (attempt.context().test().type()) {
            case "TOPIC_INTERVIEW", "MOCK", "FINAL" -> true;
            default -> false;
        };
    }

    private static java.util.Optional<Item> waiting(List<Item> items) {
        return items.stream().filter(item -> item.position() != null && item.answered() &&
                item.snapshot().open() && item.score() == null).findFirst();
    }

    private Attempt find(long owner, long id, boolean lock) {
        return attempts.find(id, owner, lock).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    private record Job(UUID id, Attempt attempt, Item item, List<InterviewProvider.Turn> turns, boolean clarify) {}
    public record Turn(long id, String question, String answer) {}
    public record Pending(long item, int position, String question, String answer, List<Turn> turns,
                          boolean busy, boolean canProcess, String error, UUID nonce, String hint) {
        public Turn unanswered() {
            return turns.stream().filter(turn -> turn.answer() == null).findFirst().orElse(null);
        }
    }
}
