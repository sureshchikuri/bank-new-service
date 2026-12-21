package com.bank.deposit;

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
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest
@ContextConfiguration(classes=FixedDepositApprovalHttpSecurityTest.Config.class)
class FixedDepositApprovalHttpSecurityTest {
    @Configuration
    @EnableMethodSecurity
    @Import(FixedDepositRateApprovalController.class)
    static class Config {
        @Bean SecurityFilterChain filter(HttpSecurity http) throws Exception {
            return http.authorizeHttpRequests(a -> a.anyRequest().authenticated())
                .oauth2ResourceServer(o -> o.jwt(j -> {})).build();
        }
    }
    @MockitoBean JwtDecoder decoder;
    @MockitoBean FixedDepositRateApprovalService service;
    @Autowired MockMvc mvc;
    private static final String PATH="/api/admin/fixed-deposit-rate-cards/{id}/approve";
    private static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor role(String role) {
        return jwt().jwt(j -> j.subject("42")).authorities(new SimpleGrantedAuthority("ROLE_"+role));
    }
    @Test void anonymousRejected() throws Exception {
        mvc.perform(post(PATH,1).with(csrf())).andExpect(status().isUnauthorized());
        verifyNoInteractions(service);
    }
    @Test void customerRejected() throws Exception {
        mvc.perform(post(PATH,1).with(csrf()).with(role("CUSTOMER"))).andExpect(status().isForbidden());
        verifyNoInteractions(service);
    }
    @Test void administratorCanApprove() throws Exception {
        mvc.perform(post(PATH,1).with(csrf()).with(role("ADMIN"))).andExpect(status().isNoContent());
        verify(service).approve(1);
    }
    @Test void invalidIdRejected() throws Exception {
        mvc.perform(post(PATH,0).with(csrf()).with(role("ADMIN"))).andExpect(status().isBadRequest());
        verifyNoInteractions(service);
    }
    @Test void serviceConflictPropagates() throws Exception {
        doThrow(new ResponseStatusException(HttpStatus.CONFLICT)).when(service).approve(1);
        mvc.perform(post(PATH,1).with(csrf()).with(role("ADMIN"))).andExpect(status().isConflict());
        verify(service).approve(1);
    }
    @Test void missingCardReturnsNotFound() throws Exception {
        doThrow(new ResponseStatusException(HttpStatus.NOT_FOUND)).when(service).approve(1);
        mvc.perform(post(PATH,1).with(csrf()).with(role("ADMIN"))).andExpect(status().isNotFound());
        verify(service).approve(1);
    }
}
