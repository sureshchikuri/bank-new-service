package com.bank.card;
import java.math.BigDecimal;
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
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(properties="bank.card.issuance.enabled=true")
@ContextConfiguration(classes=CardIssuanceHttpTest.Config.class)
class CardIssuanceHttpTest {
    @Configuration @EnableMethodSecurity @Import(CardIssuanceController.class)
    static class Config {
        @Bean SecurityFilterChain filter(HttpSecurity http) throws Exception {
            return http.authorizeHttpRequests(a->a.anyRequest().authenticated()).oauth2ResourceServer(o->o.jwt(j->{})).build();
        }
    }
    @MockitoBean JwtDecoder decoder;
    @MockitoBean CardIssuanceService service;
    @Autowired MockMvc mvc;
    private static final String BODY="{\"ownerId\":2,\"accountId\":3,\"type\":\"DEBIT\",\"dailyLimit\":5000,\"creditLimit\":0}";
    private static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor role(String role){
        return jwt().jwt(j->j.subject("42")).authorities(new SimpleGrantedAuthority("ROLE_"+role));
    }
    @Test void deniesAnonymousAndCustomer() throws Exception {
        mvc.perform(post("/api/admin/cards").with(csrf()).header("Idempotency-Key","key").contentType("application/json").content(BODY)).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/admin/cards").with(csrf()).with(role("CUSTOMER")).header("Idempotency-Key","key").contentType("application/json").content(BODY)).andExpect(status().isForbidden());
        verifyNoInteractions(service);
    }
    @Test void returnsSafeReceipt() throws Exception {
        when(service.issue(eq(42L),eq(2L),eq(3L),eq(Card.Type.DEBIT),any(BigDecimal.class),any(BigDecimal.class),eq("key")))
            .thenReturn(new CardIssuanceService.Receipt(7,3,Card.Type.DEBIT,"0123",new BigDecimal("5000"),BigDecimal.ZERO));
        mvc.perform(post("/api/admin/cards").with(csrf()).with(role("ADMIN")).header("Idempotency-Key","key").contentType("application/json").content(BODY))
            .andExpect(status().isOk()).andExpect(jsonPath("$.id").value(7)).andExpect(jsonPath("$.lastFour").value("0123"))
            .andExpect(jsonPath("$.token").doesNotExist()).andExpect(jsonPath("$.pinHash").doesNotExist());
    }
    @Test void requiresKeyAndValidLimits() throws Exception {
        mvc.perform(post("/api/admin/cards").with(csrf()).with(role("ADMIN")).contentType("application/json").content(BODY)).andExpect(status().isBadRequest());
        mvc.perform(post("/api/admin/cards").with(csrf()).with(role("ADMIN")).header("Idempotency-Key","key").contentType("application/json").content(BODY.replace("5000","-1"))).andExpect(status().isBadRequest());
        verifyNoInteractions(service);
    }
}
