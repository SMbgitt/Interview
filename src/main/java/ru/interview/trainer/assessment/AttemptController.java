package ru.interview.trainer.assessment;

import java.security.Principal;
import java.util.List;
import java.util.UUID;

import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Controller;
import org.springframework.http.HttpStatus;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import ru.interview.trainer.auth.AccountService;
import ru.interview.trainer.catalog.CatalogService;

@Controller
public class AttemptController {
    private final AttemptService attempts;
    private final AccountService accounts;
    private final CatalogService catalog;
    private final AiDialogueService dialogue;

    public AttemptController(AttemptService attempts, AccountService accounts, CatalogService catalog,
                             AiDialogueService dialogue) {
        this.attempts = attempts;
        this.accounts = accounts;
        this.catalog = catalog;
        this.dialogue = dialogue;
    }

    @GetMapping("/assessment/directions/{id}")
    String available(@PathVariable long id, Model model) {
        model.addAttribute("direction", catalog.direction(id));
        model.addAttribute("tests", attempts.tests(id));
        return "assessment/available";
    }

    @GetMapping("/interview")
    String interview(Model model) {
        model.addAttribute("interviews",attempts.textInterviews());
        model.addAttribute("aiMode",dialogue.mode());
        return "assessment/interview";
    }

    @GetMapping("/assessment/tests/{id}")
    String startPage(@PathVariable long id, @RequestParam(required = false) Long plan, Principal principal, Model model) {
        model.addAttribute("test", attempts.preview(accounts.accountId(principal.getName()), id, plan));
        model.addAttribute("aiMode", dialogue.mode());
        model.addAttribute("planId", plan);
        model.addAttribute("key", UUID.randomUUID());
        return "assessment/start";
    }

    @PostMapping("/assessment/tests/{id}")
    String start(@PathVariable long id, @RequestParam UUID key, @RequestParam(required = false) Long plan,
                 Principal principal, RedirectAttributes redirect, Model model, HttpServletResponse response) {
        try {
            return "redirect:/assessment/attempts/" + attempts.start(accounts.accountId(principal.getName()), id, key, plan);
        } catch (ResponseStatusException failure) {
            if (failure.getStatusCode() == HttpStatus.TOO_MANY_REQUESTS) {
                response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
                model.addAttribute("assessmentError", failure.getReason());
                return startPage(id, plan, principal, model);
            }
            if (failure.getStatusCode() != HttpStatus.CONFLICT) throw failure;
            redirect.addFlashAttribute("assessmentError", failure.getReason());
            if (plan != null) redirect.addAttribute("plan", plan);
            return "redirect:/assessment/tests/" + id;
        }
    }

    @GetMapping("/assessment/attempts/{id}")
    String attempt(@PathVariable long id, Principal principal, Model model) {
        long owner = accounts.accountId(principal.getName());
        var view = attempts.view(owner, id);
        if ("COMPLETED".equals(view.attempt().status())) return "redirect:/assessment/attempts/" + id + "/result";
        model.addAttribute("state", view);
        model.addAttribute("directInterview", directInterview(view.attempt()));
        model.addAttribute("pending", dialogue.pending(owner, id));
        model.addAttribute("aiMode", dialogue.mode());
        return "assessment/attempt";
    }

    @PostMapping("/assessment/attempts/{id}/answer")
    String answer(@PathVariable long id, @RequestParam long question,
                  @RequestParam(required = false) List<Long> choices, @RequestParam(required = false) String answer,
                  @RequestParam(defaultValue = "false") boolean evaluate,
                  Principal principal, RedirectAttributes redirect) {
        try {
            long owner = accounts.accountId(principal.getName());
            if (dialogue.pending(owner, id) == null) {
                attempts.answer(owner, id, question, choices == null ? List.of() : choices, answer);
                if (evaluate) queueDirectEvaluation(owner, id, question);
            }
        } catch (ResponseStatusException failure) {
            if (failure.getStatusCode() != HttpStatus.BAD_REQUEST) throw failure;
            redirect.addFlashAttribute("assessmentError", failure.getReason());
        }
        return "redirect:/assessment/attempts/" + id;
    }

    @PostMapping("/assessment/attempts/{id}/ai")
    String process(@PathVariable long id, @RequestParam long item, @RequestParam UUID nonce, Principal principal) {
        long owner = accounts.accountId(principal.getName());
        dialogue.enqueue(owner, id, item, nonce, directInterview(attempts.view(owner, id).attempt()));
        return "redirect:/assessment/attempts/" + id;
    }

    @PostMapping("/assessment/attempts/{id}/clarification")
    String clarification(@PathVariable long id, @RequestParam long item, @RequestParam long clarification,
                         @RequestParam String answer, @RequestParam(defaultValue = "false") boolean evaluate,
                         Principal principal) {
        long owner = accounts.accountId(principal.getName());
        dialogue.answerClarification(owner, id, item, clarification, answer);
        if (evaluate) queueDirectEvaluation(owner, id, item);
        return "redirect:/assessment/attempts/" + id;
    }

    private void queueDirectEvaluation(long owner, long id, long item) {
        if (!directInterview(attempts.view(owner, id).attempt())) return;
        var pending = dialogue.pending(owner, id);
        if (pending != null && pending.item() == item && pending.canProcess()) {
            dialogue.enqueue(owner, id, item, pending.nonce(), true);
        }
    }

    private static boolean directInterview(AttemptData.Attempt attempt) {
        return attempt.planId() == null && attempt.context().test().mockInterview();
    }

    @PostMapping("/assessment/attempts/{id}/finish")
    String finish(@PathVariable long id, Principal principal) {
        boolean done = attempts.finish(accounts.accountId(principal.getName()), id);
        return "redirect:/assessment/attempts/" + id + (done ? "/result" : "");
    }

    @GetMapping("/assessment/attempts/{id}/result")
    String result(@PathVariable long id, Principal principal, Model model) {
        model.addAttribute("result", attempts.result(accounts.accountId(principal.getName()), id));
        return "assessment/result";
    }
}
