package com.bank.security;

import java.time.Clock;
import java.io.IOException;
import java.util.function.Predicate;
import javax.sql.DataSource;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.dao.DataAccessException;
import org.springframework.transaction.TransactionException;
import org.springframework.web.filter.OncePerRequestFilter;

@Configuration
@ConditionalOnProperty(name="bank.rate-limit.enabled",havingValue="true")
public class ApiRateLimitConfiguration {
    @Bean
    FilterRegistrationBean<OncePerRequestFilter> apiRateLimitFilter(
        @Value("${bank.rate-limit.requests-per-minute:120}") int limit,
        @Value("${bank.rate-limit.max-clients:10000}") int maxClients,
        @Value("${bank.rate-limit.store:local}") String store,
        @Value("${bank.rate-limit.key:}") String key,
        DataSource source, ApiQuotaMetrics metrics) {
        Predicate<String> quota = switch (store) {
            case "local" -> new ApiRateLimiter(Clock.systemUTC(),limit,maxClients)::allow;
            case "mysql" -> new SharedApiQuota(source,key,limit,maxClients)::allow;
            default -> throw new IllegalArgumentException("Unknown API quota store");
        };
        return registration(quota, metrics);
    }

    static FilterRegistrationBean<OncePerRequestFilter> registration(Predicate<String> quota, ApiQuotaMetrics metrics) {
        var filter = new OncePerRequestFilter() {
            @Override protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
                    throws ServletException, IOException {
                boolean allowed;
                try {
                    allowed = quota.test(request.getRemoteAddr());
                } catch (DataAccessException | TransactionException ex) {
                    metrics.storeError();
                    reject(response, 503, "quota_unavailable");
                    return;
                }
                if (!allowed) {
                    metrics.rejected();
                    reject(response, 429, "rate_limit_exceeded");
                    return;
                }
                chain.doFilter(request, response);
            }
        };
        var registration = new FilterRegistrationBean<OncePerRequestFilter>(filter);
        registration.addUrlPatterns("/api/*");
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE+20);
        return registration;
    }

    private static void reject(HttpServletResponse response, int status, String code) throws IOException {
        response.setStatus(status);
        response.setHeader("Retry-After","60");
        response.setHeader("Cache-Control","no-store");
        response.setContentType("application/json");
        response.getWriter().write("{\"error\":\"" + code + "\"}");
    }
}
