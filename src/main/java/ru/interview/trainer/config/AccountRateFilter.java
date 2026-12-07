package ru.interview.trainer.config;

import java.io.IOException;
import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.Map;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.filter.OncePerRequestFilter;

final class AccountRateFilter extends OncePerRequestFilter {
    private static final long WINDOW_SECONDS = 600;
    private static final int CAPACITY = 10_000;
    private final Map<String,Integer> counts = new LinkedHashMap<>();
    private final Clock clock;
    private long window = -1;

    AccountRateFilter(Clock clock) { this.clock = clock; }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String route = request.getServletPath();
        if ("POST".equals(request.getMethod()) && ("/login".equals(route) || "/register".equals(route))) {
            int remaining = remaining(request.getRemoteAddr() + route, "/login".equals(route) ? 20 : 6);
            if (remaining > 0) {
                response.setHeader("Retry-After",Integer.toString(remaining));
                response.sendError(429);
                return;
            }
        }
        chain.doFilter(request,response);
    }

    private synchronized int remaining(String key, int limit) {
        long seconds = clock.instant().getEpochSecond();
        long next = seconds / WINDOW_SECONDS;
        if (window != next) {
            counts.clear();
            window = next;
        }
        int count = counts.getOrDefault(key,0);
        if (count >= limit || count == 0 && counts.size() >= CAPACITY) {
            return (int) (WINDOW_SECONDS - seconds % WINDOW_SECONDS);
        }
        counts.put(key,count+1);
        return 0;
    }
}
