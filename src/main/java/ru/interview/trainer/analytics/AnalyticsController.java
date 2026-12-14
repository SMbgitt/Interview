package ru.interview.trainer.analytics;

import static ru.interview.trainer.analytics.AnalyticsData.*;

import java.security.Principal;
import java.util.List;
import java.util.Objects;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;
import ru.interview.trainer.auth.AccountService;
import ru.interview.trainer.learning.PlanService;
import ru.interview.trainer.learning.PreparationNavigation;

@Controller
class AnalyticsController {
    private final AnalyticsRepository analytics;
    private final AccountService accounts;
    private final PlanService plans;
    private final PreparationNavigation navigation;

    AnalyticsController(AnalyticsRepository analytics, AccountService accounts, PlanService plans,
                        PreparationNavigation navigation) {
        this.analytics = analytics;
        this.accounts = accounts;
        this.plans = plans;
        this.navigation = navigation;
    }

    @GetMapping("/account")
    String dashboard(@ModelAttribute("filter") Filter filter, Principal principal, Model model) {
        long owner = accounts.accountId(principal.getName());
        var entries = plans.list(owner);
        model.addAttribute("entries",entries);
        var selected = filter.plan() == null ? entries.stream()
                .filter(row -> !row.plan().demoHistory()).findFirst().orElse(null) : plans.find(owner,filter.plan());
        model.addAttribute("selected",selected);
        model.addAttribute("nextStep",navigation.next(owner, selected));
        var scope = selected == null ? filter : new Filter(selected.plan().id(),null,null,null,null,null,
                null,null,null,null,false,null,null);
        model.addAttribute("summary",analytics.summary(owner,scope));
        model.addAttribute("recent",analytics.attempts(owner,scope,false,true,null,6));
        model.addAttribute("suggestions",analytics.recommendations(owner,scope,3));
        return "analytics/dashboard";
    }

    @GetMapping("/analytics")
    String statistics(@ModelAttribute("filter") Filter filter, Principal principal, Model model) {
        long owner = prepare(principal,filter,model);
        model.addAttribute("summary",analytics.summary(owner,filter));
        var series = analytics.attempts(owner,filter,true,false,null,100);
        model.addAttribute("series",series);
        model.addAttribute("scoreSeries",group(series.stream().filter(row -> row.score() != null).toList()));
        model.addAttribute("openSeries",group(series.stream().filter(row -> row.openCount() > 0).toList()));
        model.addAttribute("topics",analytics.topics(owner,filter));
        model.addAttribute("selected",filter.plan() == null ? null : plans.find(owner,filter.plan()));
        model.addAttribute("levels",filter.plan() == null ? List.of() : analytics.levels(owner,filter.plan()));
        model.addAttribute("suggestions",analytics.recommendations(owner,filter,10));
        return "analytics/statistics";
    }

    @GetMapping("/recommendations")
    String recommendations(@ModelAttribute("filter") Filter filter, Principal principal, Model model) {
        long owner = prepare(principal,filter,model);
        var rows = analytics.recommendations(owner,filter,21);
        page(model,rows,filter);
        model.addAttribute("groups",rows.stream().limit(20).collect(java.util.stream.Collectors.groupingBy(
                row -> row.direction() + " / " + row.chapter() + " / " + row.name(),
                java.util.LinkedHashMap::new,java.util.stream.Collectors.toList())));
        return "analytics/recommendations";
    }

    @GetMapping("/assessment/attempts")
    String history(@ModelAttribute("filter") Filter filter, Principal principal, Model model) {
        long owner = prepare(principal,filter,model);
        page(model,analytics.attempts(owner,filter,false,true,null,21),filter);
        return "analytics/history";
    }

    @GetMapping("/assessment/compare")
    String compare(@RequestParam long first, @RequestParam long second, Principal principal, Model model) {
        long owner = accounts.accountId(principal.getName());
        if (first == second) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Выберите разные попытки");
        var filter = new Filter(null,null,null,null,null,null,null,null,null,null,true,null,null);
        var a = completed(owner,filter,first);
        var b = completed(owner,filter,second);
        boolean comparable = a.direction() == b.direction() && a.type().equals(b.type()) && a.demo() == b.demo()
                && a.version().equals(b.version()) && Objects.equals(a.models(),b.models())
                && Objects.equals(a.questionSet(),b.questionSet()) && Objects.equals(a.qualification(),b.qualification());
        var before = errors(a);
        var after = errors(b);
        model.addAttribute("comparison",new Comparison(a,b,b.score().subtract(a.score()),comparable,
                after.stream().filter(error -> !before.contains(error)).toList(),
                before.stream().filter(error -> !after.contains(error)).toList()));
        return "analytics/compare";
    }

    private Attempt completed(long owner, Filter filter, long id) {
        return analytics.attempts(owner,filter,true,true,id,1).stream().filter(row -> row.score() != null)
                .findFirst().orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    private long prepare(Principal p, Filter filter, Model model) {
        if (filter.q() != null && filter.q().length() > 100 || filter.qualification() != null
                && filter.qualification().length() > 100 || filter.from() != null && filter.to() != null
                && filter.from().isAfter(filter.to())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Проверьте фильтры");
        }
        long owner = accounts.accountId(p.getName());
        if (filter.plan() != null) plans.find(owner,filter.plan());
        model.addAttribute("entries",plans.list(owner));
        model.addAttribute("types",List.of("DIAGNOSTIC","PRACTICE","TOPIC_INTERVIEW","MOCK","FINAL"));
        model.addAttribute("directions",analytics.directions());
        model.addAttribute("chapters",analytics.chapters());
        model.addAttribute("topicChoices",analytics.topicChoices());
        model.addAttribute("qualifications",analytics.qualifications());
        return owner;
    }

    private static void page(Model model, List<?> rows, Filter filter) {
        model.addAttribute("rows",rows.stream().limit(20).toList());
        model.addAttribute("previous",Math.max(0,filter.offset()/20-1));
        model.addAttribute("next",rows.size() > 20 && filter.offset()/20 < 1000 ? filter.offset()/20+1 : null);
    }

    private static java.util.Map<String,List<Attempt>> group(List<Attempt> rows) {
        return rows.stream().collect(java.util.stream.Collectors.groupingBy(Attempt::type,java.util.TreeMap::new,
                java.util.stream.Collectors.toList()));
    }

    private static List<String> errors(Attempt attempt) {
        return attempt.errors() == null ? List.of() : attempt.errors().lines().toList();
    }
}
