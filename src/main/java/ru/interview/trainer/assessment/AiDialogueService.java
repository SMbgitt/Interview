package ru.interview.trainer.assessment;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;
import ru.interview.trainer.ai.AiFailure;
import ru.interview.trainer.ai.AiPrompts;
import ru.interview.trainer.ai.AiReply;
import ru.interview.trainer.ai.AiSettings;
import ru.interview.trainer.ai.InterviewProvider;
import ru.interview.trainer.assessment.AttemptData.Attempt;
import ru.interview.trainer.assessment.AttemptData.Item;

@Service
public class AiDialogueService {
    private final AttemptRepository attempts;
    private final AttemptService assessment;
    private final InterviewHistory history;
    private final InterviewProvider interviewer;
    private final OpenAnswerEvaluator evaluator;
    private final AiSettings settings;
    private final TransactionTemplate transaction;

    public AiDialogueService(AttemptRepository attempts, AttemptService assessment, InterviewHistory history,
                             InterviewProvider interviewer, OpenAnswerEvaluator evaluator, AiSettings settings,
                             TransactionTemplate transaction) {
        this.attempts = attempts;
        this.assessment = assessment;
        this.history = history;
        this.interviewer = interviewer;
        this.evaluator = evaluator;
        this.settings = settings;
        this.transaction = transaction;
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
                    history.busy(id), history.count(id) < settings.maxRequests(), state.error(), UUID.randomUUID(),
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
                    assessment.finishWhenReady(owner, id);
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
        int available = settings.maxRequests() - history.count(id);
        if (available <= 0) {
            history.error(itemId, "BUDGET");
            return null;
        }
        long evaluationsLeft = items.stream().filter(row -> row.snapshot().open() && row.score() == null).count();
        boolean clarify = interviewMode(attempt) && !history.state(itemId).closed()
                && turns.size() < settings.maxClarifications() && available > evaluationsLeft;
        String model = settings.mode() == AiSettings.Mode.MOCK ? "local-mock"
                : (clarify ? settings.interviewerModel() : settings.evaluatorModel());
        if (!history.claim(nonce, id, itemId, clarify ? "INTERVIEW" : "EVALUATE", mode(),
                model, clarify ? AiPrompts.INTERVIEWER : AiPrompts.EVALUATOR,
                settings.timeout().toSeconds() + 15)) return null;
        history.error(itemId, null);
        return new Job(nonce, attempt, item, turns, clarify);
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
