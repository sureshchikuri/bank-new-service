package com.bank.loan;

import java.math.BigDecimal;
import java.time.LocalDate;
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

@WebMvcTest(properties="bank.loan.disbursement.enabled=true")
@ContextConfiguration(classes=LoanDisbursementHttpTest.Config.class)
class LoanDisbursementHttpTest {
    @Configuration @EnableMethodSecurity @Import(LoanDisbursementController.class)
    static class Config {
        @Bean SecurityFilterChain filter(HttpSecurity http) throws Exception {
            return http.authorizeHttpRequests(a->a.anyRequest().authenticated())
                .oauth2ResourceServer(o->o.jwt(j->{})).build();
        }
    }
    @MockitoBean JwtDecoder decoder;
    @MockitoBean LoanDisbursementService service;
    @Autowired MockMvc mvc;
    private static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor role(String role,String subject){
        return jwt().jwt(j->j.subject(subject)).authorities(new SimpleGrantedAuthority("ROLE_"+role));
    }
    @Test void rejectsAnonymousAndCustomer() throws Exception {
        mvc.perform(post("/api/admin/loans/9/disburse").with(csrf())).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/admin/loans/9/disburse").with(csrf()).with(role("CUSTOMER","42"))).andExpect(status().isForbidden());
        verifyNoInteractions(service);
    }
    @Test void rejectsInvalidIdentityAndId() throws Exception {
        mvc.perform(post("/api/admin/loans/9/disburse").with(csrf()).with(role("ADMIN","bad"))).andExpect(status().isForbidden());
        mvc.perform(post("/api/admin/loans/0/disburse").with(csrf()).with(role("ADMIN","42"))).andExpect(status().isBadRequest());
        verifyNoInteractions(service);
    }
    @Test void returnsStoredReceiptOnRetry() throws Exception {
        var date=LocalDate.of(2026,1,1);
        when(service.disburse(eq(42L),eq(9L),any(LocalDate.class))).thenReturn(new LoanDisbursementService.Receipt(9,17,new BigDecimal("100000.00"),date));
        for(int i=0;i<2;i++)mvc.perform(post("/api/admin/loans/9/disburse").with(csrf()).with(role("ADMIN","42")))
            .andExpect(status().isOk()).andExpect(jsonPath("$.loanId").value(9)).andExpect(jsonPath("$.transactionId").value(17));
        verify(service,times(2)).disburse(eq(42L),eq(9L),any(LocalDate.class));
    }
    @Test void propagatesConflict() throws Exception {
        when(service.disburse(anyLong(),anyLong(),any(LocalDate.class))).thenThrow(new ResponseStatusException(HttpStatus.CONFLICT));
        mvc.perform(post("/api/admin/loans/9/disburse").with(csrf()).with(role("ADMIN","42"))).andExpect(status().isConflict());
    }
}
