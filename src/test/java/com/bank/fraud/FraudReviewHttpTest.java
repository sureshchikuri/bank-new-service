package com.bank.fraud;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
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
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(properties="bank.fraud.review.enabled=true")
@ContextConfiguration(classes=FraudReviewHttpTest.Config.class)
class FraudReviewHttpTest {
    @Configuration @EnableMethodSecurity @Import(FraudReviewController.class)
    static class Config {
        @Bean SecurityFilterChain filter(HttpSecurity http) throws Exception {
            return http.authorizeHttpRequests(a->a.anyRequest().authenticated()).oauth2ResourceServer(o->o.jwt(j->{})).build();
        }
    }
    @MockitoBean JwtDecoder decoder;
    @MockitoBean FraudReviewService service;
    @Autowired MockMvc mvc;
    @Test void authorizationAndReview() throws Exception {
        mvc.perform(get("/api/admin/fraud-alerts")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/admin/fraud-alerts").with(jwt().jwt(j->j.subject("42")).authorities(new SimpleGrantedAuthority("ROLE_CUSTOMER")))).andExpect(status().isForbidden());
        mvc.perform(post("/api/admin/fraud-alerts/7/review?outcome=ESCALATED").with(csrf()).with(jwt().jwt(j->j.subject("42")).authorities(new SimpleGrantedAuthority("ROLE_CUSTOMER")))).andExpect(status().isForbidden());
        verifyNoInteractions(service);
        when(service.list(42L,0L,50,null)).thenReturn(List.of());
        mvc.perform(get("/api/admin/fraud-alerts").with(jwt().jwt(j->j.subject("42")).authorities(new SimpleGrantedAuthority("ROLE_ADMIN")))).andExpect(status().isOk());
        mvc.perform(post("/api/admin/fraud-alerts/7/review?outcome=ESCALATED").with(csrf()).with(jwt().jwt(j->j.subject("42")).authorities(new SimpleGrantedAuthority("ROLE_ADMIN")))).andExpect(status().isNoContent());
        mvc.perform(get("/api/admin/fraud-alerts?status=OPEN").with(jwt().jwt(j->j.subject("42")).authorities(new SimpleGrantedAuthority("ROLE_ADMIN")))).andExpect(status().isOk());
        verify(service).list(42L,0L,50,FraudReviewService.ReviewStatus.OPEN);
        verify(service).review(42L,7L,FraudReviewService.Outcome.ESCALATED);
    }
}
