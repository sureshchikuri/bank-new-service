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

@WebMvcTest(properties="bank.loan.application.enabled=true")
@ContextConfiguration(classes=LoanApplicationHttpTest.Config.class)
class LoanApplicationHttpTest {
    @Configuration @EnableMethodSecurity @Import(LoanApplicationController.class)
    static class Config {
        @Bean SecurityFilterChain filter(HttpSecurity http) throws Exception {
            return http.authorizeHttpRequests(a->a.anyRequest().authenticated())
                .oauth2ResourceServer(o->o.jwt(j->{})).build();
        }
    }
    @MockitoBean JwtDecoder decoder;
    @MockitoBean IdempotentLoanApplicationService applications;
    @Autowired MockMvc mvc;
    private static final String BODY="{\"accountId\":12,\"type\":\"HOME\",\"principal\":100000.00,\"tenureMonths\":120}";
    private org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder request(String key,String body){
        return post("/api/loans").with(csrf()).header("Idempotency-Key",key).contentType("application/json").content(body);
    }
    private static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor role(String role){
        return jwt().jwt(j->j.subject("42")).authorities(new SimpleGrantedAuthority("ROLE_"+role));
    }
    @Test void anonymousAndAdminRejected() throws Exception {
        mvc.perform(request("loan-1",BODY)).andExpect(status().isUnauthorized());
        mvc.perform(request("loan-1",BODY).with(role("ADMIN"))).andExpect(status().isForbidden());
        verifyNoInteractions(applications);
    }
    @Test void invalidInputRejected() throws Exception {
        mvc.perform(request("bad key",BODY).with(role("CUSTOMER"))).andExpect(status().isBadRequest());
        mvc.perform(request("loan-1",BODY.replace("120","0")).with(role("CUSTOMER"))).andExpect(status().isBadRequest());
        verifyNoInteractions(applications);
    }
    @Test void authenticatedApplicationAndReplay() throws Exception {
        when(applications.apply(eq(42L),eq(12L),eq(Loan.Type.HOME),eq(new BigDecimal("100000.00")),eq(120),eq("loan-1"),any(LocalDate.class))).thenReturn(99L);
        for(int i=0;i<2;i++)mvc.perform(request("loan-1",BODY).with(role("CUSTOMER")))
            .andExpect(status().isCreated()).andExpect(jsonPath("$.id").value(99));
        verify(applications,times(2)).apply(eq(42L),eq(12L),eq(Loan.Type.HOME),eq(new BigDecimal("100000.00")),eq(120),eq("loan-1"),any(LocalDate.class));
    }
    @Test void conflictingKeyPropagates() throws Exception {
        when(applications.apply(anyLong(),anyLong(),any(),any(),anyInt(),anyString(),any())).thenThrow(new ResponseStatusException(HttpStatus.CONFLICT));
        mvc.perform(request("loan-1",BODY).with(role("CUSTOMER"))).andExpect(status().isConflict());
    }
}
