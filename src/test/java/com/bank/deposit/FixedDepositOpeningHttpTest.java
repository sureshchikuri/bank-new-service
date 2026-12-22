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

@WebMvcTest
@ContextConfiguration(classes=FixedDepositOpeningHttpTest.Config.class)
class FixedDepositOpeningHttpTest {
    @Configuration
    @EnableMethodSecurity
    @Import(FixedDepositOpeningController.class)
    static class Config {
        @Bean SecurityFilterChain filter(HttpSecurity http) throws Exception {
            return http.authorizeHttpRequests(a->a.anyRequest().authenticated())
                .oauth2ResourceServer(o->o.jwt(j->{})).build();
        }
    }
    @MockitoBean JwtDecoder decoder;
    @MockitoBean FixedDepositOpeningService opening;
    @Autowired MockMvc mvc;
    private static final String PATH="/api/fixed-deposits";
    private static final String BODY="{\"accountId\":12,\"principal\":1500.00,\"tenureDays\":30}";
    private static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor role(String role,String subject){
        return jwt().jwt(j->j.subject(subject)).authorities(new SimpleGrantedAuthority("ROLE_"+role));
    }
    private org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder request(String body){
        return post(PATH).with(csrf()).header("Idempotency-Key","fd-1").contentType("application/json").content(body);
    }
    @Test void anonymousRejected() throws Exception {
        mvc.perform(request(BODY)).andExpect(status().isUnauthorized());
        verifyNoInteractions(opening);
    }
    @Test void adminRejected() throws Exception {
        mvc.perform(request(BODY).with(role("ADMIN","42"))).andExpect(status().isForbidden());
        verifyNoInteractions(opening);
    }
    @Test void invalidSubjectRejected() throws Exception {
        mvc.perform(request(BODY).with(role("CUSTOMER","invalid"))).andExpect(status().isForbidden());
        verifyNoInteractions(opening);
    }
    @Test void invalidPrincipalRejected() throws Exception {
        mvc.perform(request(BODY.replace("1500.00","999.00")).with(role("CUSTOMER","42"))).andExpect(status().isBadRequest());
        verifyNoInteractions(opening);
    }
    @Test void missingKeyRejected() throws Exception {
        mvc.perform(post(PATH).with(csrf()).with(role("CUSTOMER","42")).contentType("application/json").content(BODY)).andExpect(status().isBadRequest());
        verifyNoInteractions(opening);
    }
    @Test void opensUsingAuthenticatedIdentityAndBankDate() throws Exception {
        when(opening.open(eq(42L),eq(12L),eq(new BigDecimal("1500.00")),eq(30),eq("fd-1"),any(LocalDate.class))).thenReturn(99L);
        var before=LocalDate.now(ZoneId.of("Asia/Kolkata"));
        mvc.perform(request(BODY).with(role("CUSTOMER","42"))).andExpect(status().isCreated())
            .andExpect(header().string("Location","/api/fixed-deposits/99")).andExpect(jsonPath("$.id").value(99));
        var after=LocalDate.now(ZoneId.of("Asia/Kolkata"));
        verify(opening).open(eq(42L),eq(12L),eq(new BigDecimal("1500.00")),eq(30),eq("fd-1"),argThat(d->!d.isBefore(before)&&!d.isAfter(after)));
    }
    @Test void conflictPropagates() throws Exception {
        when(opening.open(eq(42L),eq(12L),any(),eq(30),eq("fd-1"),any())).thenThrow(new ResponseStatusException(HttpStatus.CONFLICT));
        mvc.perform(request(BODY).with(role("CUSTOMER","42"))).andExpect(status().isConflict());
    }
}
