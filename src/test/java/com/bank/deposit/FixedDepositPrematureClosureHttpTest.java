package com.bank.deposit;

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

@WebMvcTest(properties="bank.fixed-deposit.premature-closure.enabled=true")
@ContextConfiguration(classes=FixedDepositPrematureClosureHttpTest.Config.class)
class FixedDepositPrematureClosureHttpTest {
    @Configuration
    @EnableMethodSecurity
    @Import(FixedDepositPrematureClosureController.class)
    static class Config {
        @Bean SecurityFilterChain filter(HttpSecurity http) throws Exception {
            return http.authorizeHttpRequests(a->a.anyRequest().authenticated())
                .oauth2ResourceServer(o->o.jwt(j->{})).build();
        }
    }
    @MockitoBean JwtDecoder decoder;
    @MockitoBean FixedDepositPrematureClosureService closure;
    @Autowired MockMvc mvc;
    private static final String PATH="/api/fixed-deposits/99/premature-closure";
    private static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor role(String role,String subject){
        return jwt().jwt(j->j.subject(subject)).authorities(new SimpleGrantedAuthority("ROLE_"+role));
    }
    @Test void anonymousRejected() throws Exception {
        mvc.perform(post(PATH).with(csrf())).andExpect(status().isUnauthorized());
        verifyNoInteractions(closure);
    }
    @Test void adminRejected() throws Exception {
        mvc.perform(post(PATH).with(csrf()).with(role("ADMIN","42"))).andExpect(status().isForbidden());
        verifyNoInteractions(closure);
    }
    @Test void invalidSubjectRejected() throws Exception {
        mvc.perform(post(PATH).with(csrf()).with(role("CUSTOMER","invalid"))).andExpect(status().isForbidden());
        verifyNoInteractions(closure);
    }
    @Test void invalidIdRejected() throws Exception {
        mvc.perform(post(PATH.replace("/99/","/0/")).with(csrf()).with(role("CUSTOMER","42"))).andExpect(status().isBadRequest());
        verifyNoInteractions(closure);
    }
    @Test void returnsReceiptUsingTrustedIdentityAndDate() throws Exception {
        when(closure.close(eq(42L),eq(99L),any(LocalDate.class)))
            .thenReturn(new FixedDepositPrematureClosureService.Receipt(99,123,new BigDecimal("1040.60")));
        var before=LocalDate.now(ZoneId.of("Asia/Kolkata"));
        for(int i=0;i<2;i++){
            mvc.perform(post(PATH).with(csrf()).with(role("CUSTOMER","42")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.depositId").value(99))
                .andExpect(jsonPath("$.transactionId").value(123)).andExpect(jsonPath("$.amount").value(1040.60));
        }
        var after=LocalDate.now(ZoneId.of("Asia/Kolkata"));
        verify(closure,times(2)).close(eq(42L),eq(99L),argThat(d->!d.isBefore(before)&&!d.isAfter(after)));
    }
    @Test void foreignDepositAndPolicyConflictPropagate() throws Exception {
        when(closure.close(eq(42L),eq(99L),any(LocalDate.class)))
            .thenThrow(new ResponseStatusException(HttpStatus.NOT_FOUND))
            .thenThrow(new ResponseStatusException(HttpStatus.CONFLICT));
        mvc.perform(post(PATH).with(csrf()).with(role("CUSTOMER","42"))).andExpect(status().isNotFound());
        mvc.perform(post(PATH).with(csrf()).with(role("CUSTOMER","42"))).andExpect(status().isConflict());
    }
}
