package com.bank.loan;

import java.math.BigDecimal;
import java.time.LocalDate;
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
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(properties="bank.loan.query.enabled=true")
@ContextConfiguration(classes=LoanQueryHttpTest.Config.class)
class LoanQueryHttpTest {
    @Configuration @EnableMethodSecurity @Import(LoanQueryController.class)
    static class Config {
        @Bean SecurityFilterChain filter(HttpSecurity http) throws Exception {
            return http.authorizeHttpRequests(a->a.anyRequest().authenticated())
                .oauth2ResourceServer(o->o.jwt(j->{})).build();
        }
    }
    @MockitoBean JwtDecoder decoder;
    @MockitoBean LoanQueryService service;
    @Autowired MockMvc mvc;
    private static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor role(String role,String subject){
        return jwt().jwt(j->j.subject(subject)).authorities(new SimpleGrantedAuthority("ROLE_"+role));
    }
    @Test void protectsBothEndpoints() throws Exception {
        for(String path:List.of("/api/loans/9","/api/loans/9/installments")){
            mvc.perform(get(path)).andExpect(status().isUnauthorized());
            mvc.perform(get(path).with(role("ADMIN","42"))).andExpect(status().isForbidden());
            mvc.perform(get(path).with(role("CUSTOMER","invalid"))).andExpect(status().isForbidden());
        }
        mvc.perform(get("/api/loans/0").with(role("CUSTOMER","42"))).andExpect(status().isBadRequest());
        verifyNoInteractions(service);
    }
    @Test void returnsOwnedLoanAndSchedule() throws Exception {
        var date=LocalDate.of(2026,1,1);
        when(service.details(42,9)).thenReturn(new LoanQueryService.Summary(9,5,"PERSONAL","ACTIVE",
            new BigDecimal("1000.00"),BigDecimal.ZERO,2,new BigDecimal("500.00"),date,null));
        when(service.installments(42,9)).thenReturn(List.of(new LoanQueryService.Installment(1,date.plusMonths(1),
            new BigDecimal("500.00"),BigDecimal.ZERO,new BigDecimal("500.00"),"PAID",date.plusMonths(1),17L)));
        mvc.perform(get("/api/loans/9").with(role("CUSTOMER","42"))).andExpect(status().isOk())
            .andExpect(jsonPath("$.outstandingPrincipal").value(500));
        mvc.perform(get("/api/loans/9/installments").with(role("CUSTOMER","42"))).andExpect(status().isOk())
            .andExpect(jsonPath("$[0].status").value("PAID")).andExpect(jsonPath("$[0].transactionId").value(17));
        verify(service).details(42,9);
        verify(service).installments(42,9);
    }
    @Test void concealsForeignLoan() throws Exception {
        when(service.details(42,9)).thenThrow(new ResponseStatusException(HttpStatus.NOT_FOUND));
        when(service.installments(42,9)).thenThrow(new ResponseStatusException(HttpStatus.NOT_FOUND));
        mvc.perform(get("/api/loans/9").with(role("CUSTOMER","42"))).andExpect(status().isNotFound());
        mvc.perform(get("/api/loans/9/installments").with(role("CUSTOMER","42"))).andExpect(status().isNotFound());
    }
}
