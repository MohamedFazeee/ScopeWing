package com.scopewing.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * In-memory sliding-window rate limiter for authentication and analysis requests.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 2)
public class RateLimitFilter extends OncePerRequestFilter {

    private static final long WINDOW_MS = 60_000L;

    private final int maxRequestsPerMinute;
    private final int maxCompanySearchRequestsPerMinute;
    private final Map<String, Deque<Long>> requestWindows = new ConcurrentHashMap<>();

    public RateLimitFilter(AppProperties properties) {
        this.maxRequestsPerMinute = properties.rateLimitPerMinute() > 0 ? properties.rateLimitPerMinute() : 10;
        this.maxCompanySearchRequestsPerMinute = Math.max(30, this.maxRequestsPerMinute * 3);
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        String path = request.getRequestURI();
        String group = rateLimitGroup(request.getMethod(), path);
        if (group != null) {
            String clientKey = group + ":" + resolveClientIp(request);
            int limit = "company-search".equals(group)
                    ? maxCompanySearchRequestsPerMinute : maxRequestsPerMinute;
            if (!allowRequest(clientKey, Instant.now().toEpochMilli(), limit)) {
                response.setStatus(429);
                response.setContentType(MediaType.APPLICATION_JSON_VALUE);
                response.setCharacterEncoding(StandardCharsets.UTF_8.name());
                response.getWriter().write("{\"error\":\"Rate limit exceeded. Try again in a minute.\"}");
                return;
            }
        }
        filterChain.doFilter(request, response);
    }

    public boolean allowRequest(String clientKey, long nowMs) {
        return allowRequest(clientKey, nowMs, maxRequestsPerMinute);
    }

    private boolean allowRequest(String clientKey, long nowMs, int limit) {
        Deque<Long> timestamps = requestWindows.computeIfAbsent(clientKey, k -> new ArrayDeque<>());
        synchronized (timestamps) {
            long cutoff = nowMs - WINDOW_MS;
            while (!timestamps.isEmpty() && timestamps.peekFirst() <= cutoff) {
                timestamps.pollFirst();
            }
            if (timestamps.size() >= limit) {
                return false;
            }
            timestamps.addLast(nowMs);
            return true;
        }
    }

    private static String resolveClientIp(HttpServletRequest request) {
        return request.getRemoteAddr() != null ? request.getRemoteAddr() : "unknown";
    }

    private static String rateLimitGroup(String method, String path) {
        if ("GET".equalsIgnoreCase(method) && "/api/companies/search".equals(path)) {
            return "company-search";
        }
        if (!"POST".equalsIgnoreCase(method)) {
            return null;
        }
        if ("/api/analyze".equals(path)) {
            return "analysis";
        }
        if ("/api/auth/login".equals(path) || "/api/auth/register".equals(path)
                || "/api/auth/send-otp".equals(path) || "/api/auth/verify-otp".equals(path)) {
            return "authentication";
        }
        return null;
    }
}
