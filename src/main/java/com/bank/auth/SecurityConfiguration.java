package com.bank.auth;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;
import org.springframework.security.web.SecurityFilterChain;

@Configuration
@EnableMethodSecurity
public class SecurityConfiguration {
    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http,
        @org.springframework.beans.factory.annotation.Value("${bank.local-cors:false}") boolean localCors) throws Exception {
        var roles = new JwtGrantedAuthoritiesConverter();
        roles.setAuthoritiesClaimName("roles");
        roles.setAuthorityPrefix("ROLE_");
        var converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(roles);
        var cors = new org.springframework.web.cors.CorsConfiguration();
        cors.setAllowedOrigins(java.util.List.of("http://localhost:5173"));
        cors.setAllowedMethods(java.util.List.of("GET", "POST", "PATCH", "OPTIONS"));
        cors.setAllowedHeaders(java.util.List.of("Authorization", "Content-Type", "Idempotency-Key", "Accept"));
        var source = new org.springframework.web.cors.UrlBasedCorsConfigurationSource();
        if (localCors) source.registerCorsConfiguration("/api/**", cors);
        return http
            .cors(c -> c.configurationSource(source))
            .addFilterBefore(new AuthRateLimitFilter(),
                org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter.class)
            .csrf(csrf -> csrf.disable())
            .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .formLogin(f -> f.disable())
            .httpBasic(b -> b.disable())
            .logout(l -> l.disable())
            .oauth2ResourceServer(o -> o.jwt(j -> j.jwtAuthenticationConverter(converter)))
            .authorizeHttpRequests(a -> a
                .requestMatchers(HttpMethod.GET, "/v3/api-docs", "/v3/api-docs/**", "/v3/api-docs.yaml", "/swagger-ui.html", "/swagger-ui/**").hasRole("ADMIN")
                .requestMatchers(HttpMethod.GET, "/actuator/health/liveness", "/actuator/health/readiness").permitAll()
                .requestMatchers(HttpMethod.POST, "/api/auth/register", "/api/auth/login",
                    "/api/auth/activation/request", "/api/auth/activation/verify",
                    "/api/auth/password/request", "/api/auth/password/reset").permitAll()
                .requestMatchers("/api/customers/me").hasRole("CUSTOMER")
                .requestMatchers("/api/admin/customers/*/kyc").hasRole("ADMIN")
                .requestMatchers("/api/accounts", "/api/accounts/*").hasRole("CUSTOMER")
                .requestMatchers("/api/admin/accounts/*/status").hasRole("ADMIN")
                .requestMatchers(HttpMethod.POST,"/api/transactions/transfer","/api/transactions/transfer-by-number","/api/transactions/transfer-status",
                    "/api/transactions/transfer-recovery","/api/transactions/transfer-recovery/acknowledge",
                    "/api/transactions/transfer-recovery/cancel").hasRole("CUSTOMER")
                .requestMatchers(HttpMethod.GET,"/api/transactions/transfer-recovery").hasRole("CUSTOMER")
                .requestMatchers(HttpMethod.POST,"/api/admin/cash/deposit","/api/admin/cash/withdraw").hasRole("ADMIN")
                .requestMatchers(HttpMethod.GET,"/api/accounts/*/statement").hasRole("CUSTOMER")
                .requestMatchers(HttpMethod.POST,
                    "/api/cheque-books/*/issue",
                    "/api/cheque-books/*/reject",
                    "/api/cheques/*/present",
                    "/api/cheques/*/clear",
                    "/api/cheques/*/bounce",
                    "/api/admin/fixed-deposit-rate-cards/*/approve",
                    "/api/admin/loans/*/approve",
                    "/api/admin/loans/*/reject",
                    "/api/admin/loans/*/disburse",
                    "/api/admin/cards",
                    "/api/admin/cards/*/authorize-reset",
                    "/api/admin/fraud-alerts/*/review",
                    "/api/admin/transfer-recovery/redact").hasRole("ADMIN")
                .requestMatchers(HttpMethod.GET,
                    "/api/admin/customers/pending",
                    "/api/admin/accounts/pending",
                    "/api/admin/loans/pending",
                    "/api/admin/cheques/pending",
                    "/api/admin/audit-events",
                    "/api/admin/fraud-alerts",
                    "/api/admin/reports/*",
                    "/api/admin/monitoring/*",
                    "/api/admin/reconciliation/runs",
                    "/api/admin/reconciliation/runs/*/findings",
                    "/api/admin/reconciliation/alerts").hasRole("ADMIN")
                .requestMatchers(HttpMethod.POST,"/api/admin/reconciliation/advance","/api/admin/reconciliation/findings/*/review").hasRole("ADMIN")
                .requestMatchers(HttpMethod.GET,
                    "/api/cheque-books",
                    "/api/cheques",
                    "/api/fixed-deposits",
                    "/api/fixed-deposits/*",
                    "/api/fixed-deposits/*/closure-preview",
                    "/api/loans",
                    "/api/cards",
                    "/api/loans/*",
                    "/api/loans/*/installments",
                    "/api/cards/*",
                    "/api/cards/*/transactions").hasRole("CUSTOMER")
                .requestMatchers(HttpMethod.POST,
                    "/api/cheque-books",
                    "/api/cheques/*/stop",
                    "/api/fixed-deposits",
                    "/api/fixed-deposits/preview",
                    "/api/loans/preview",
                    "/api/fixed-deposits/*/premature-closure",
                    "/api/loans",
                    "/api/loans/*/installments/*/pay",
                    "/api/cards/*/activate",
                    "/api/cards/*/block",
                    "/api/cards/*/pin",
                    "/api/cards/*/daily-limit",
                    "/api/cards/*/debit-purchases",
                    "/api/cards/*/credit-purchases",
                    "/api/cards/*/credit-repayments").hasRole("CUSTOMER")
                .anyRequest().denyAll())
            .build();
    }
}
