package com.bank.card;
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

@WebMvcTest(properties="bank.card.lifecycle.enabled=true")
@ContextConfiguration(classes=CardLifecycleHttpTest.Config.class)
class CardLifecycleHttpTest {
    @Configuration @EnableMethodSecurity @Import(CardLifecycleController.class)
    static class Config {
        @Bean SecurityFilterChain filter(HttpSecurity http) throws Exception {
            return http.authorizeHttpRequests(a->a.anyRequest().authenticated()).oauth2ResourceServer(o->o.jwt(j->{})).build();
        }
    }
    @MockitoBean JwtDecoder decoder;
    @MockitoBean CardPinService pins;
    @Autowired MockMvc mvc;
    private static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor role(String role){
        return jwt().jwt(j->j.subject("42")).authorities(new SimpleGrantedAuthority("ROLE_"+role));
    }
    @Test void ownerCanActivateAndBlock() throws Exception {
        mvc.perform(post("/api/cards/7/activate").with(csrf()).with(role("CUSTOMER")).contentType("application/json").content("{\"pin\":\"0123\"}")).andExpect(status().isNoContent());
        mvc.perform(post("/api/cards/7/block").with(csrf()).with(role("CUSTOMER"))).andExpect(status().isNoContent());
        verify(pins).activate(42,7,"0123");verify(pins).block(42,7);
    }
    @Test void onlyAdminCanAuthorizeReset() throws Exception {
        String body="{\"ownerId\":2}";
        mvc.perform(post("/api/admin/cards/7/authorize-reset").with(csrf()).with(role("CUSTOMER")).contentType("application/json").content(body)).andExpect(status().isForbidden());
        mvc.perform(post("/api/admin/cards/7/authorize-reset").with(csrf()).with(role("ADMIN")).contentType("application/json").content(body)).andExpect(status().isNoContent());
        verify(pins).authorizeReset(42,2,7);
    }
    @Test void rejectsInvalidPinAndUnauthorizedActivation() throws Exception {
        mvc.perform(post("/api/cards/7/activate").with(csrf()).with(role("CUSTOMER")).contentType("application/json").content("{\"pin\":\"abc\"}")).andExpect(status().isBadRequest());
        mvc.perform(post("/api/cards/7/activate").with(csrf()).with(role("ADMIN")).contentType("application/json").content("{\"pin\":\"0123\"}")).andExpect(status().isForbidden());
        mvc.perform(post("/api/cards/7/block").with(csrf())).andExpect(status().isUnauthorized());
        verifyNoInteractions(pins);
    }
}
