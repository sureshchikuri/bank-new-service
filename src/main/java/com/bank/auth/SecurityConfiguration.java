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
    SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        var roles = new JwtGrantedAuthoritiesConverter();
        roles.setAuthoritiesClaimName("roles");
        roles.setAuthorityPrefix("ROLE_");
        var converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(roles);
        return http
            .addFilterBefore(new AuthRateLimitFilter(),
                org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter.class)
            .csrf(csrf -> csrf.disable())
            .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .formLogin(f -> f.disable())
            .httpBasic(b -> b.disable())
            .logout(l -> l.disable())
            .oauth2ResourceServer(o -> o.jwt(j -> j.jwtAuthenticationConverter(converter)))
            .authorizeHttpRequests(a -> a
                .requestMatchers(HttpMethod.POST, "/api/auth/register", "/api/auth/login",
                    "/api/auth/activation/request", "/api/auth/activation/verify",
                    "/api/auth/password/request", "/api/auth/password/reset").permitAll()
                .requestMatchers("/api/customers/me").hasRole("CUSTOMER")
                .requestMatchers("/api/admin/customers/*/kyc").hasRole("ADMIN")
                .requestMatchers("/api/accounts", "/api/accounts/*").hasRole("CUSTOMER")
                .requestMatchers("/api/admin/accounts/*/status").hasRole("ADMIN")
                .requestMatchers(HttpMethod.POST,"/api/transactions/transfer").hasRole("CUSTOMER")
                .requestMatchers(HttpMethod.POST,"/api/admin/cash/deposit","/api/admin/cash/withdraw").hasRole("ADMIN")
                .requestMatchers(HttpMethod.GET,"/api/accounts/*/statement").hasRole("CUSTOMER")
                .anyRequest().denyAll())
            .build();
    }
}
