package ru.interview.trainer.learning;

import java.security.Principal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import ru.interview.trainer.assessment.AttemptData.Test;
import ru.interview.trainer.assessment.AttemptService;
import ru.interview.trainer.auth.AccountService;
import ru.interview.trainer.catalog.CatalogService;
import ru.interview.trainer.catalog.ReadingProgress;
import ru.interview.trainer.learning.PlanData.TopicProgress;

@Controller
public class PlanController {
    private final PlanService plans;
    private final AccountService accounts;
    private final CatalogService catalog;
    private final AttemptService attempts;
    private final PreparationNavigation navigation;
    private final ReadingProgress reading;

    public PlanController(PlanService plans, AccountService accounts, CatalogService catalog, AttemptService attempts,
                          PreparationNavigation navigation, ReadingProgress reading) {
        this.plans = plans;
        this.accounts = accounts;
        this.catalog = catalog;
        this.attempts = attempts;
        this.navigation = navigation;
        this.reading = reading;
    }

    @GetMapping("/plans")
    String list(Principal principal, Model model) {
        var entries = plans.list(owner(principal));
        model.addAttribute("active", entries.stream()
                .filter(row -> !row.plan().demoHistory() && !"COMPLETED".equals(row.plan().status())).toList());
        model.addAttribute("completed", entries.stream()
                .filter(row -> !row.plan().demoHistory() && "COMPLETED".equals(row.plan().status())).toList());
        model.addAttribute("demo", entries.stream().filter(row -> row.plan().demoHistory()).toList());
        return "learning/plans";
    }

    @GetMapping("/plans/directions/{id}")
    String startPage(@PathVariable long id, Model model) {
        model.addAttribute("direction", catalog.direction(id));
        return "learning/start";
    }

    @PostMapping("/plans/directions/{id}")
    String start(@PathVariable long id, Principal principal) {
        return "redirect:/plans/" + plans.start(owner(principal), id);
    }

    @GetMapping("/plans/{id}")
    String detail(@PathVariable long id, Principal principal, Model model) {
        long owner = owner(principal);
        var summary = plans.find(owner, id);
        var tests = attempts.planTests(owner, id);
        Map<Long, Test> thematic = new LinkedHashMap<>();
        tests.stream().filter(test -> "TOPIC_INTERVIEW".equals(test.type()))
                .forEach(test -> thematic.putIfAbsent(test.targetId(), test));
        model.addAttribute("summary", summary);
        model.addAttribute("nextStep", navigation.next(owner, summary, tests));
        Map<Long, List<TopicProgress>> chapters = new LinkedHashMap<>();
        for (var row : summary.progress().topics()) {
            chapters.computeIfAbsent(row.topic().chapterId(), ignored -> new java.util.ArrayList<>()).add(row);
        }
        model.addAttribute("chapters", chapters.values());
        model.addAttribute("readingStates", reading.topics(owner,
                summary.progress().topics().stream().map(row -> row.topic().id()).toList()));
        model.addAttribute("diagnostic", first(tests, "DIAGNOSTIC"));
        model.addAttribute("mock", first(tests, "MOCK"));
        model.addAttribute("finalTest", first(tests, "FINAL"));
        model.addAttribute("thematic", thematic);
        model.addAttribute("practice", tests.stream().filter(test -> "PRACTICE".equals(test.type())).toList());
        return "learning/plan";
    }

    private long owner(Principal principal) { return accounts.accountId(principal.getName()); }

    private static Test first(List<Test> tests, String mode) {
        return tests.stream().filter(test -> mode.equals(test.type())).findFirst().orElse(null);
    }
}
