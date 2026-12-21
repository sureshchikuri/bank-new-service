package com.bank.cheque;

import com.bank.ledger.LedgerService;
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
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest
@ContextConfiguration(classes=ChequeHttpSecurityTest.Config.class)
class ChequeHttpSecurityTest {
    @Configuration
    @EnableMethodSecurity
    @Import({ChequeSettlementController.class,ChequePresentationController.class,ChequeBounceController.class})
    static class Config {
        @Bean SecurityFilterChain filter(HttpSecurity http)throws Exception{
            return http.csrf(csrf->csrf.disable()).authorizeHttpRequests(a->a.anyRequest().authenticated())
                .oauth2ResourceServer(o->o.jwt(j->{})).build();
        }
    }
    @MockitoBean JwtDecoder decoder;
    @MockitoBean ChequeSettlementService settlement;
    @MockitoBean ChequePresentationService presentation;
    @MockitoBean ChequeBounceService bounce;
    @Autowired MockMvc mvc;
    @Test void unauthenticatedRequestIsRejected()throws Exception{
        mvc.perform(post("/api/cheques/2/present")).andExpect(status().isUnauthorized());
        verifyNoInteractions(presentation);
    }
    @Test void customerCannotAccessAdministratorEndpoints()throws Exception{
        var customer=jwt().authorities(new SimpleGrantedAuthority("ROLE_CUSTOMER"));
        mvc.perform(post("/api/cheques/2/present").with(customer)).andExpect(status().isForbidden());
        mvc.perform(post("/api/cheques/2/bounce").with(customer)).andExpect(status().isForbidden());
        mvc.perform(post("/api/cheques/2/clear").with(customer).contentType("application/json").content("{\"amount\":10}")).andExpect(status().isForbidden());
        verifyNoInteractions(settlement,presentation,bounce);
    }
    @Test void administratorCanAccessEndpoints()throws Exception{
        var admin=jwt().jwt(j->j.subject("1")).authorities(new SimpleGrantedAuthority("ROLE_ADMIN"));
        when(settlement.clear(1L,2L,BigDecimal.TEN)).thenReturn(new LedgerService.Receipt(9L));
        mvc.perform(post("/api/cheques/2/present").with(admin)).andExpect(status().isNoContent());
        mvc.perform(post("/api/cheques/2/bounce").with(admin)).andExpect(status().isNoContent());
        mvc.perform(post("/api/cheques/2/clear").with(admin).contentType("application/json").content("{\"amount\":10}")).andExpect(status().isOk()).andExpect(jsonPath("$.transactionId").value(9));
        verify(presentation).present(2L);verify(bounce).bounce(2L);verify(settlement).clear(1L,2L,BigDecimal.TEN);
    }
}
