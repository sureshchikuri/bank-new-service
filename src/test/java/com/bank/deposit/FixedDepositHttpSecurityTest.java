package com.bank.deposit;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.*;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest
@ContextConfiguration(classes=FixedDepositHttpSecurityTest.Config.class)
class FixedDepositHttpSecurityTest {
    @Configuration
    @EnableMethodSecurity
    @Import(FixedDepositQueryController.class)
    static class Config {
        @Bean SecurityFilterChain filter(HttpSecurity http) throws Exception {
            return http.authorizeHttpRequests(a -> a.anyRequest().authenticated())
                .oauth2ResourceServer(o -> o.jwt(j -> {})).build();
        }
    }
    @MockitoBean JwtDecoder decoder;
    @MockitoBean FixedDepositQueryService service;
    @Autowired MockMvc mvc;

    @Test void anonymousRequestsAreRejected() throws Exception {
        mvc.perform(get("/api/fixed-deposits")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/fixed-deposits/99")).andExpect(status().isUnauthorized());
        verifyNoInteractions(service);
    }

    @Test void nonCustomerRequestsAreRejected() throws Exception {
        var admin = jwt().jwt(j -> j.subject("1")).authorities(new SimpleGrantedAuthority("ROLE_ADMIN"));
        mvc.perform(get("/api/fixed-deposits").with(admin)).andExpect(status().isForbidden());
        mvc.perform(get("/api/fixed-deposits/99").with(admin)).andExpect(status().isForbidden());
        verifyNoInteractions(service);
    }

    @Test void listUsesAuthenticatedIdentityNotRequestParameter() throws Exception {
        when(service.list(10L, 5L, 20)).thenReturn(List.of());
        mvc.perform(get("/api/fixed-deposits").param("userId","99").param("afterId","5").param("limit","20")
            .with(jwt().jwt(j -> j.subject("10")).authorities(new SimpleGrantedAuthority("ROLE_CUSTOMER"))))
            .andExpect(status().isOk()).andExpect(content().json("[]"));
        verify(service).list(10L, 5L, 20);
    }

    @Test void inaccessibleDepositReturnsNotFound() throws Exception {
        when(service.get(10L,99L)).thenThrow(new org.springframework.web.server.ResponseStatusException(
            org.springframework.http.HttpStatus.NOT_FOUND));
        mvc.perform(get("/api/fixed-deposits/99")
            .with(jwt().jwt(j -> j.subject("10")).authorities(new SimpleGrantedAuthority("ROLE_CUSTOMER"))))
            .andExpect(status().isNotFound());
        verify(service).get(10L,99L);
    }
}
