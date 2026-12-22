package com.bank.audit;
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
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(properties="bank.audit.query.enabled=true")
@ContextConfiguration(classes=AuditQueryHttpTest.Config.class)
class AuditQueryHttpTest {
    @Configuration @EnableMethodSecurity @Import(AuditQueryController.class)
    static class Config {
        @Bean SecurityFilterChain filter(HttpSecurity http) throws Exception {
            return http.authorizeHttpRequests(a->a.anyRequest().authenticated()).oauth2ResourceServer(o->o.jwt(j->{})).build();
        }
    }
    @MockitoBean JwtDecoder decoder;
    @MockitoBean AuditQueryService queries;
    @Autowired MockMvc mvc;
    @Test void restrictsAuditHistoryToAdmin() throws Exception {
        mvc.perform(get("/api/admin/audit-events")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/admin/audit-events").with(jwt().jwt(j->j.subject("42")).authorities(new SimpleGrantedAuthority("ROLE_CUSTOMER")))).andExpect(status().isForbidden());
        verifyNoInteractions(queries);
        when(queries.history(42L,7L,"LEDGER_POSTED",10L,20)).thenReturn(List.of());
        mvc.perform(get("/api/admin/audit-events?actor=7&action=LEDGER_POSTED&afterId=10&limit=20").with(jwt().jwt(j->j.subject("42")).authorities(new SimpleGrantedAuthority("ROLE_ADMIN")))).andExpect(status().isOk()).andExpect(content().json("[]"));
        verify(queries).history(42L,7L,"LEDGER_POSTED",10L,20);
    }
}
