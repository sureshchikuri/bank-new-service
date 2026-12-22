package com.bank.card;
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
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(properties="bank.card.debit-purchase.enabled=true")
@ContextConfiguration(classes=DebitCardPurchaseHttpTest.Config.class)
class DebitCardPurchaseHttpTest {
    @Configuration @EnableMethodSecurity @Import(DebitCardPurchaseController.class)
    static class Config {
        @Bean SecurityFilterChain filter(HttpSecurity http) throws Exception {
            return http.authorizeHttpRequests(a->a.anyRequest().authenticated()).oauth2ResourceServer(o->o.jwt(j->{})).build();
        }
    }
    @MockitoBean JwtDecoder decoder;
    @MockitoBean DebitCardPurchaseService purchases;
    @Autowired MockMvc mvc;
    private static final String PATH="/api/cards/7/debit-purchases";
    private static final String BODY="{\"amount\":100,\"pin\":\"0123\"}";
    private static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor role(String role){
        return jwt().jwt(j->j.subject("42")).authorities(new SimpleGrantedAuthority("ROLE_"+role));
    }
    @Test void rejectsUnauthorizedAndInvalidRequests() throws Exception {
        mvc.perform(post(PATH).with(csrf()).header("Idempotency-Key","key").contentType("application/json").content(BODY)).andExpect(status().isUnauthorized());
        mvc.perform(post(PATH).with(csrf()).with(role("ADMIN")).header("Idempotency-Key","key").contentType("application/json").content(BODY)).andExpect(status().isForbidden());
        mvc.perform(post(PATH).with(csrf()).with(role("CUSTOMER")).contentType("application/json").content(BODY)).andExpect(status().isBadRequest());
        mvc.perform(post(PATH).with(csrf()).with(role("CUSTOMER")).header("Idempotency-Key","key").contentType("application/json").content(BODY.replace("100","-1"))).andExpect(status().isBadRequest());
        verifyNoInteractions(purchases);
    }
    @Test void returnsReceiptWithoutPin() throws Exception {
        when(purchases.purchase(eq(42L),eq(7L),any(BigDecimal.class),eq("key"),eq("0123"),any(LocalDate.class)))
            .thenReturn(new DebitCardPurchaseService.Receipt(DebitCardPurchaseService.Status.PAID,9L,new BigDecimal("100.00"),LocalDate.of(2026,1,1)));
        mvc.perform(post(PATH).with(csrf()).with(role("CUSTOMER")).header("Idempotency-Key","key").contentType("application/json").content(BODY))
            .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("PAID")).andExpect(jsonPath("$.transactionId").value(9)).andExpect(jsonPath("$.pin").doesNotExist());
    }
}
