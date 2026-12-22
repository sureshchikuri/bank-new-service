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

@WebMvcTest(properties="bank.loan.repayment.enabled=true")
@ContextConfiguration(classes=LoanRepaymentHttpTest.Config.class)
class LoanRepaymentHttpTest {
    @Configuration @EnableMethodSecurity @Import(LoanRepaymentController.class)
    static class Config {
        @Bean SecurityFilterChain filter(HttpSecurity http) throws Exception {
            return http.authorizeHttpRequests(a->a.anyRequest().authenticated()).oauth2ResourceServer(o->o.jwt(j->{})).build();
        }
    }
    @MockitoBean JwtDecoder decoder;
    @MockitoBean LoanRepaymentService service;
    @Autowired MockMvc mvc;
    private static final String URL="/api/loans/9/installments/1/pay";
    private static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor role(String role,String subject){
        return jwt().jwt(j->j.subject(subject)).authorities(new SimpleGrantedAuthority("ROLE_"+role));
    }
    @Test void rejectsUnauthorized() throws Exception {
        mvc.perform(post(URL).with(csrf())).andExpect(status().isUnauthorized());
        mvc.perform(post(URL).with(csrf()).with(role("ADMIN","42"))).andExpect(status().isForbidden());
        verifyNoInteractions(service);
    }
    @Test void rejectsInvalidInputs() throws Exception {
        mvc.perform(post(URL).with(csrf()).with(role("CUSTOMER","bad"))).andExpect(status().isForbidden());
        mvc.perform(post("/api/loans/9/installments/0/pay").with(csrf()).with(role("CUSTOMER","42"))).andExpect(status().isBadRequest());
        verifyNoInteractions(service);
    }
    @Test void returnsReceiptOnReplay() throws Exception {
        when(service.repay(eq(42L),eq(9L),eq(1),any(LocalDate.class))).thenReturn(new LoanRepaymentService.Receipt(9,1,17,new BigDecimal("1000.00"),LocalDate.of(2026,1,1)));
        for(int i=0;i<2;i++)mvc.perform(post(URL).with(csrf()).with(role("CUSTOMER","42"))).andExpect(status().isOk()).andExpect(jsonPath("$.transactionId").value(17));
        verify(service,times(2)).repay(eq(42L),eq(9L),eq(1),any(LocalDate.class));
    }
    @Test void propagatesConflict() throws Exception {
        when(service.repay(anyLong(),anyLong(),anyInt(),any(LocalDate.class))).thenThrow(new ResponseStatusException(HttpStatus.CONFLICT));
        mvc.perform(post(URL).with(csrf()).with(role("CUSTOMER","42"))).andExpect(status().isConflict());
    }
}
