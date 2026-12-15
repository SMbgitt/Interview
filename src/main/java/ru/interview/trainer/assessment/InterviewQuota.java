package ru.interview.trainer.assessment;

import java.math.BigDecimal;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;
import ru.interview.trainer.ai.AiLimits;
import ru.interview.trainer.ai.AiSettings;

@Component
class InterviewQuota {
    private final JdbcTemplate jdbc;
    private final AiLimits limits;

    InterviewQuota(JdbcTemplate jdbc, AiLimits limits) {
        this.jdbc = jdbc;
        this.limits = limits;
    }

    void checkStart(long owner, int evaluations, AiSettings.Mode mode) {
        lock();
        Counts starts = jdbc.queryForObject("""
                SELECT count(*) FILTER (WHERE user_id=?),count(*)
                FROM user_tests WHERE started_at >= now() - interval '10 minutes'
                """, (row, index) -> new Counts(row.getLong(1), row.getLong(2)), owner);
        if (starts.user >= limits.attemptsPerUser() || starts.app >= limits.attemptsPerApp()) {
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "Лимит новых попыток. Попробуйте позже");
        }
        if (evaluations > 0 && mode != AiSettings.Mode.MOCK && !canReserve(owner, evaluations)) {
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "Недостаточно дневного бюджета для оценивания");
        }
    }

    boolean canCall(long owner, AiSettings.Mode mode, int minimumCalls) {
        lock();
        Counts calls = jdbc.queryForObject("""
                SELECT count(*) FILTER (WHERE t.user_id=?),count(*)
                FROM interview_ai_calls c JOIN user_tests t ON t.id=c.user_test_id
                WHERE c.started_at >= now() - interval '10 minutes'
                """, (row, index) -> new Counts(row.getLong(1), row.getLong(2)), owner);
        return calls.user < limits.callsPerUser() && calls.app < limits.callsPerApp()
                && (mode == AiSettings.Mode.MOCK || canReserve(owner, minimumCalls));
    }

    private boolean canReserve(long owner, int requests) {
        Spend spend = jdbc.queryForObject("""
                SELECT coalesce(sum(coalesce(c.cost, greatest(c.reserved_cost, ?)))
                                   FILTER (WHERE t.user_id=?),0),
                       coalesce(sum(coalesce(c.cost, greatest(c.reserved_cost, ?))),0)
                FROM interview_ai_calls c JOIN user_tests t ON t.id=c.user_test_id
                WHERE c.mode IN ('OPENROUTER','DEEPSEEK') AND c.started_at >= now() - interval '24 hours'
                """, (row, index) -> new Spend(row.getBigDecimal(1), row.getBigDecimal(2)),
                AiLimits.CALL_RESERVATION, owner, AiLimits.CALL_RESERVATION);
        BigDecimal reserve = AiLimits.CALL_RESERVATION.multiply(BigDecimal.valueOf(requests));
        return spend.user.add(reserve).compareTo(limits.dailyUserUsd()) <= 0
                && spend.app.add(reserve).compareTo(limits.dailyAppUsd()) <= 0;
    }

    private void lock() {
        // Serialize the budget check and following insert across JVMs using the same database.
        jdbc.execute("SELECT pg_advisory_xact_lock(527034, 9)");
    }

    private record Counts(long user, long app) {}
    private record Spend(BigDecimal user, BigDecimal app) {}
}
