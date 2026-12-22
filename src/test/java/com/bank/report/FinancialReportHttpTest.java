package com.bank.report;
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

@WebMvcTest(properties="bank.reports.enabled=true")
@ContextConfiguration(classes=FinancialReportHttpTest.Config.class)
class FinancialReportHttpTest {
    @Configuration @EnableMethodSecurity @Import(FinancialReportController.class)
    static class Config {
        @Bean SecurityFilterChain filter(HttpSecurity http) throws Exception {
            return http.authorizeHttpRequests(a->a.anyRequest().authenticated()).oauth2ResourceServer(o->o.jwt(j->{})).build();
        }
    }
    @MockitoBean JwtDecoder decoder;
    @MockitoBean FinancialReportService reports;
    @Autowired MockMvc mvc;
    @Test void adminOnlyCsvDownload() throws Exception {
        String path="/api/admin/reports/ACCOUNTS";
        mvc.perform(get(path)).andExpect(status().isUnauthorized());
        mvc.perform(get(path).with(jwt().jwt(j->j.subject("42")).authorities(new SimpleGrantedAuthority("ROLE_CUSTOMER")))).andExpect(status().isForbidden());
        verifyNoInteractions(reports);
        when(reports.export(42L,FinancialReportService.Report.ACCOUNTS,0L,500,null,null)).thenReturn("id,type,status,balance\r\n");
        mvc.perform(get(path).with(jwt().jwt(j->j.subject("42")).authorities(new SimpleGrantedAuthority("ROLE_ADMIN"))))
            .andExpect(status().isOk()).andExpect(header().string("Content-Disposition","attachment; filename=accounts.csv"))
            .andExpect(header().string("Cache-Control","no-store")).andExpect(content().string("id,type,status,balance\r\n"));
    }
}
