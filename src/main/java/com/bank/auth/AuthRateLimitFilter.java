package com.bank.auth;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import org.springframework.web.filter.OncePerRequestFilter;

final class AuthRateLimitFilter extends OncePerRequestFilter {
    private static final int LIMIT = 30;
    private static final int MAX_CLIENTS = 10000;
    private static final long WINDOW = 60_000_000_000L;
    private final Map<String, Bucket> buckets = new HashMap<>();
    private record Bucket(long start, int count) {}

    synchronized boolean allow(String address, long now) {
        var bucket = buckets.get(address);
        if (bucket == null || now - bucket.start() >= WINDOW) {
            if (buckets.size() >= MAX_CLIENTS) {
                buckets.entrySet().removeIf(e -> now - e.getValue().start() >= WINDOW);
                if (buckets.size() >= MAX_CLIENTS && !buckets.containsKey(address)) return false;
            }
            buckets.put(address, new Bucket(now, 1));
            return true;
        }
        if (bucket.count() >= LIMIT) return false;
        buckets.put(address, new Bucket(bucket.start(), bucket.count() + 1));
        return true;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !"POST".equals(request.getMethod())
            || !request.getServletPath().startsWith("/api/auth/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
            FilterChain chain) throws ServletException, IOException {
        if (!allow(request.getRemoteAddr(), System.nanoTime())) {
            response.setStatus(429);
            response.setHeader("Retry-After", "60");
            return;
        }
        chain.doFilter(request, response);
    }
}
