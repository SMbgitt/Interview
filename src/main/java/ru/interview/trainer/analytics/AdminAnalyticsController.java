package ru.interview.trainer.analytics;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import ru.interview.trainer.ai.AiLimits;

@Controller
class AdminAnalyticsController {
    private final JdbcTemplate jdbc;
    private final AiLimits limits;

    AdminAnalyticsController(JdbcTemplate jdbc, AiLimits limits) {
        this.jdbc = jdbc;
        this.limits = limits;
    }

    @GetMapping("/admin/analytics")
    String dashboard(Model model) {
        model.addAttribute("totals",jdbc.queryForMap("""
                SELECT (SELECT count(*) FROM users) users,
                       (SELECT count(*) FROM user_plans WHERE status IN ('DIAGNOSTIC','ACTIVE') AND NOT demo_history) active,
                       (SELECT count(*) FROM user_plans WHERE status='COMPLETED' AND NOT demo_history) completed,
                       (SELECT count(*) FROM user_review) reviews,
                       (SELECT count(*) FROM user_tests WHERE started_at >= now()-interval '10 minutes') starts
                """));
        model.addAttribute("programs",jdbc.queryForList("""
                SELECT d.name,l.name qualification,count(p.id) plans,count(distinct p.user_id) candidates
                FROM directions d JOIN levels l ON l.id=d.level_id
                LEFT JOIN user_plans p ON p.direction_id=d.id AND NOT p.demo_history
                GROUP BY d.id,l.id ORDER BY plans DESC,d.name LIMIT 100
                """));
        model.addAttribute("attempts",jdbc.queryForList("""
                SELECT coalesce(t.attempt_context->'program'->>'direction',d.name) direction,
                       coalesce(t.attempt_context->'test'->>'type',b.test_type) kind,
                       count(*) total,count(*) FILTER (WHERE t.status='COMPLETED') completed,
                       count(*) FILTER (WHERE t.status='IN_PROGRESS') running
                FROM user_tests t JOIN tests b ON b.id=t.test_id
                LEFT JOIN directions d ON d.id=(t.attempt_context->'test'->>'directionId')::bigint
                GROUP BY 1,2 ORDER BY total DESC,1,2 LIMIT 100
                """));
        model.addAttribute("models",jdbc.queryForList("""
                SELECT mode,model,count(*) total,count(*) FILTER (WHERE status='DONE') success,
                       count(*) FILTER (WHERE status='ERROR') failed,sum(input_tokens) input,
                       sum(output_tokens) output,sum(cost) known,
                       count(*) FILTER (WHERE cost IS NULL AND mode IN ('OPENROUTER','DEEPSEEK')) unknown,
                       sum(reserved_cost) reserved
                FROM interview_ai_calls GROUP BY mode,model ORDER BY mode,total DESC LIMIT 100
                """));
        model.addAttribute("errors",jdbc.queryForList("""
                SELECT mode,error_code,count(*) total FROM interview_ai_calls WHERE status='ERROR'
                GROUP BY mode,error_code ORDER BY mode,total DESC LIMIT 100
                """));
        model.addAttribute("usage",jdbc.queryForMap("""
                SELECT count(*) FILTER (WHERE started_at >= now()-interval '10 minutes') calls,
                       coalesce(sum(coalesce(cost,greatest(reserved_cost,0.06))) FILTER (
                           WHERE mode IN ('OPENROUTER','DEEPSEEK') AND started_at >= now()-interval '24 hours'),0) spend
                FROM interview_ai_calls
                """));
        model.addAttribute("limits",limits);
        return "analytics/admin";
    }
}
