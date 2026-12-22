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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(properties={"bank.card.credit.enabled=true","bank.card.query.enabled=true"})
@ContextConfiguration(classes=CreditCardHttpTest.Config.class)
class CreditCardHttpTest {
    @Configuration @EnableMethodSecurity @Import({CreditCardController.class,CardQueryController.class})
    static class Config {
        @Bean SecurityFilterChain filter(HttpSecurity http) throws Exception {
            return http.authorizeHttpRequests(a->a.anyRequest().authenticated()).oauth2ResourceServer(o->o.jwt(j->{})).build();
        }
    }
    @MockitoBean JwtDecoder decoder;
    @MockitoBean CreditCardPurchaseService purchases;
    @MockitoBean CreditCardRepaymentService repayments;
    @MockitoBean CardQueryService queries;
    @Autowired MockMvc mvc;
    private static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor role(String role){
        return jwt().jwt(j->j.subject("42")).authorities(new SimpleGrantedAuthority("ROLE_"+role));
    }
    @Test void rejectsUnauthorizedAndInvalidCreditRequests() throws Exception {
        mvc.perform(post("/api/cards/7/credit-purchases").with(csrf()).with(role("ADMIN")).header("Idempotency-Key","key").contentType("application/json").content("{\"amount\":100,\"pin\":\"1234\"}")).andExpect(status().isForbidden());
        mvc.perform(post("/api/cards/7/credit-repayments").with(csrf()).with(role("CUSTOMER")).header("Idempotency-Key","key").contentType("application/json").content("{\"amount\":-1}")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/cards/7")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/cards/7").with(role("ADMIN"))).andExpect(status().isForbidden());
        verifyNoInteractions(purchases,repayments,queries);
    }
    @Test void returnsCreditReceiptsAndSafeDetails() throws Exception {
        var date=LocalDate.of(2026,1,1);
        when(purchases.purchase(eq(42L),eq(7L),any(BigDecimal.class),eq("key"),eq("1234"),any(LocalDate.class)))
            .thenReturn(new CreditCardPurchaseService.Receipt(CreditCardPurchaseService.Status.PAID,9L,BigDecimal.TEN,date));
        when(repayments.repay(eq(42L),eq(7L),any(BigDecimal.class),eq("key"),any(LocalDate.class)))
            .thenReturn(new CreditCardRepaymentService.Receipt(10L,BigDecimal.TEN,date));
        when(queries.details(42,7)).thenReturn(new CardQueryService.Details(7,3,"CREDIT","ACTIVE","0123",BigDecimal.TEN,BigDecimal.TEN,BigDecimal.ZERO,BigDecimal.TEN));
        mvc.perform(post("/api/cards/7/credit-purchases").with(csrf()).with(role("CUSTOMER")).header("Idempotency-Key","key").contentType("application/json").content("{\"amount\":10,\"pin\":\"1234\"}")).andExpect(status().isOk()).andExpect(jsonPath("$.purchaseId").value(9)).andExpect(jsonPath("$.pin").doesNotExist());
        mvc.perform(post("/api/cards/7/credit-repayments").with(csrf()).with(role("CUSTOMER")).header("Idempotency-Key","key").contentType("application/json").content("{\"amount\":10}")).andExpect(status().isOk()).andExpect(jsonPath("$.transactionId").value(10));
        mvc.perform(get("/api/cards/7").with(role("CUSTOMER"))).andExpect(status().isOk()).andExpect(jsonPath("$.lastFour").value("0123")).andExpect(jsonPath("$.token").doesNotExist()).andExpect(jsonPath("$.pinHash").doesNotExist());
    }
}
