package ru.interview.trainer.analytics;

import static ru.interview.trainer.analytics.AnalyticsData.*;

import java.security.Principal;
import java.util.List;
import java.util.Objects;
import jakarta.servlet.http.HttpServletResponse;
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
    String compare(@RequestParam(required = false) Long first, @RequestParam(required = false) Long second,
                   @ModelAttribute("filter") Filter filter, Principal principal, Model model, HttpServletResponse response) {
        long owner = accounts.accountId(principal.getName());
        if (first == null || second == null) return comparePicker(owner, filter, model);
        var unfiltered = new Filter(null,null,null,null,null,null,null,null,null,null,true,null,null);
        var a = completed(owner,unfiltered,first);
        var b = completed(owner,unfiltered,second);
        String problem = comparisonProblem(a,b);
        if (problem != null) {
            response.setStatus(HttpStatus.BAD_REQUEST.value());
            model.addAttribute("compareError",problem);
            return comparePicker(owner, filter, model);
        }
        boolean comparable = a.version().equals(b.version()) && Objects.equals(a.models(),b.models())
                && Objects.equals(a.questionSet(),b.questionSet()) && Objects.equals(a.qualification(),b.qualification());
        var before = errors(a);
        var after = errors(b);
        model.addAttribute("comparison",new Comparison(a,b,b.score().subtract(a.score()),comparable,
                after.stream().filter(error -> !before.contains(error)).toList(),
                before.stream().filter(error -> !after.contains(error)).toList()));
        return "analytics/compare";
    }

    private String comparePicker(long owner, Filter filter, Model model) {
        boolean invalidPeriod = filter.from() != null && filter.to() != null && filter.from().isAfter(filter.to());
        if (invalidPeriod) {
            model.addAttribute("compareError", "Дата начала должна быть раньше даты окончания или совпадать с ней.");
        }
        var types = List.of("MOCK","TOPIC_INTERVIEW","PRACTICE","DIAGNOSTIC","FINAL");
        model.addAttribute("types",types);
        model.addAttribute("directions",analytics.directions());
        var topics = filter.direction() == null ? List.<Choice>of() : analytics.topicChoices(filter.direction());
        model.addAttribute("topicChoices",topics);
        boolean hasType = filter.type() != null && types.contains(filter.type());
        if (filter.direction() == null || !hasType || invalidPeriod) {
            model.addAttribute("candidates",List.of());
        } else {
            Long topic = topics.stream().anyMatch(choice -> Objects.equals(choice.id(),filter.topic())) ? filter.topic() : null;
            var scope = new Filter(null,filter.direction(),null,null,topic,filter.type(),
                    null,filter.from(),filter.to(),null,filter.demo(),null,null);
            model.addAttribute("candidates","TOPIC_INTERVIEW".equals(filter.type()) && topic == null ? List.of()
                    : analytics.comparisonCandidates(owner,scope));
        }
        return "analytics/compare-picker";
    }

    private static String comparisonProblem(Attempt a, Attempt b) {
        if (a.id() == b.id()) return "Выберите две разные попытки.";
        if (a.direction() != b.direction()) return "Сравнивайте попытки из одного направления.";
        if (!a.type().equals(b.type())) return "Сравнивайте попытки одного вида.";
        if (a.demo() != b.demo()) return "Демонстрационные и зачётные результаты сравниваются отдельно.";
        if ("TOPIC_INTERVIEW".equals(a.type()) && !Objects.equals(a.target(),b.target())) {
            return "Для сравнения тематических проверок выберите одну тему.";
        }
        return null;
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
