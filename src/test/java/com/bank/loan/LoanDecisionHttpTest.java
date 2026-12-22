package com.bank.loan;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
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

@WebMvcTest(properties="bank.loan.decision.enabled=true")
@ContextConfiguration(classes=LoanDecisionHttpTest.Config.class)
class LoanDecisionHttpTest {
    @Configuration @EnableMethodSecurity @Import(LoanDecisionController.class)
    static class Config {
        @Bean SecurityFilterChain filter(HttpSecurity http) throws Exception {
            return http.authorizeHttpRequests(a->a.anyRequest().authenticated())
                .oauth2ResourceServer(o->o.jwt(j->{})).build();
        }
    }
    @MockitoBean JwtDecoder decoder;
    @MockitoBean LoanDecisionService decisions;
    @Autowired MockMvc mvc;
    private static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor role(String role,String subject){
        return jwt().jwt(j->j.subject(subject)).authorities(new SimpleGrantedAuthority("ROLE_"+role));
    }
    @Test void anonymousAndCustomerRejected() throws Exception {
        for(String action:new String[]{"approve","reject"}){
            mvc.perform(post("/api/admin/loans/9/"+action).with(csrf())).andExpect(status().isUnauthorized());
            mvc.perform(post("/api/admin/loans/9/"+action).with(csrf()).with(role("CUSTOMER","42"))).andExpect(status().isForbidden());
        }
        verifyNoInteractions(decisions);
    }
    @Test void invalidIdentityAndLoanRejected() throws Exception {
        mvc.perform(post("/api/admin/loans/9/approve").with(csrf()).with(role("ADMIN","bad"))).andExpect(status().isForbidden());
        mvc.perform(post("/api/admin/loans/0/reject").with(csrf()).with(role("ADMIN","42"))).andExpect(status().isBadRequest());
        verifyNoInteractions(decisions);
    }
    @Test void approvalUsesAuthenticatedAdminAndTrustedDate() throws Exception {
        when(decisions.decide(eq(42L),eq(9L),eq(true),any(LocalDate.class)))
            .thenReturn(new LoanDecisionService.Decision(9,"APPROVED",3L,new BigDecimal("8.1250")));
        LocalDate before=LocalDate.now(ZoneId.of("Asia/Kolkata"));
        mvc.perform(post("/api/admin/loans/9/approve").with(csrf()).with(role("ADMIN","42")))
            .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("APPROVED")).andExpect(jsonPath("$.policyId").value(3));
        LocalDate after=LocalDate.now(ZoneId.of("Asia/Kolkata"));
        verify(decisions).decide(eq(42L),eq(9L),eq(true),argThat(d->!d.isBefore(before)&&!d.isAfter(after)));
    }
    @Test void rejectionAndConflict() throws Exception {
        when(decisions.decide(eq(42L),eq(9L),eq(false),any(LocalDate.class)))
            .thenReturn(new LoanDecisionService.Decision(9,"REJECTED",null,null));
        mvc.perform(post("/api/admin/loans/9/reject").with(csrf()).with(role("ADMIN","42")))
            .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("REJECTED"));
        when(decisions.decide(eq(42L),eq(9L),eq(true),any(LocalDate.class)))
            .thenThrow(new ResponseStatusException(HttpStatus.CONFLICT));
        mvc.perform(post("/api/admin/loans/9/approve").with(csrf()).with(role("ADMIN","42")))
            .andExpect(status().isConflict());
    }
}
