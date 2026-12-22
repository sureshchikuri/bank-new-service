package com.bank.security;

import java.time.Clock;
import java.io.IOException;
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
import org.springframework.web.filter.OncePerRequestFilter;

@Configuration
@ConditionalOnProperty(name="bank.rate-limit.enabled",havingValue="true")
public class ApiRateLimitConfiguration {
    @Bean
    FilterRegistrationBean<OncePerRequestFilter> apiRateLimitFilter(
        @Value("${bank.rate-limit.requests-per-minute:120}") int limit,
        @Value("${bank.rate-limit.max-clients:10000}") int maxClients){
        var limiter=new ApiRateLimiter(Clock.systemUTC(),limit,maxClients);
        var filter=new OncePerRequestFilter(){
            @Override protected void doFilterInternal(HttpServletRequest request,HttpServletResponse response,FilterChain chain)
                throws ServletException,IOException {
                if(limiter.allow(request.getRemoteAddr())){chain.doFilter(request,response);return;}
                response.setStatus(429);
                response.setHeader("Retry-After","60");
                response.setHeader("Cache-Control","no-store");
                response.setContentType("application/json");
                response.getWriter().write("{\"error\":\"rate_limit_exceeded\"}");
            }
        };
        var registration=new FilterRegistrationBean<OncePerRequestFilter>(filter);
        registration.addUrlPatterns("/api/*");
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE+20);
        return registration;
    }
}
