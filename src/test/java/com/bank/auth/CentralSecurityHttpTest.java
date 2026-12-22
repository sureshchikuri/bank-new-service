package com.bank.auth;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.*;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest
@ContextConfiguration(classes=CentralSecurityHttpTest.Config.class)
class CentralSecurityHttpTest {
    @Configuration @Import({SecurityConfiguration.class,Probe.class})
    static class Config {}
    @RestController
    static class Probe {
        @RequestMapping("/api/**") String probe(){return "ok";}
    }
    @MockitoBean JwtDecoder decoder;
    @Autowired MockMvc mvc;
    @Test void actualFilterSeparatesRolesAndDeniesUnknownRoutes() throws Exception {
        String[][] routes={{"POST","ADMIN","/api/cheque-books/7/issue"},
            {"POST","ADMIN","/api/cheque-books/7/reject"},
            {"POST","ADMIN","/api/cheques/7/present"},
            {"POST","ADMIN","/api/cheques/7/clear"},
            {"POST","ADMIN","/api/cheques/7/bounce"},
            {"POST","ADMIN","/api/admin/fixed-deposit-rate-cards/7/approve"},
            {"POST","ADMIN","/api/admin/loans/7/approve"},
            {"POST","ADMIN","/api/admin/loans/7/reject"},
            {"POST","ADMIN","/api/admin/loans/7/disburse"},
            {"POST","ADMIN","/api/admin/cards"},
            {"POST","ADMIN","/api/admin/cards/7/authorize-reset"},
            {"POST","ADMIN","/api/admin/fraud-alerts/7/review"},
            {"GET","ADMIN","/api/admin/audit-events"},
            {"GET","ADMIN","/api/admin/fraud-alerts"},
            {"GET","ADMIN","/api/admin/reports/7"},
            {"GET","CUSTOMER","/api/cheque-books"},
            {"GET","CUSTOMER","/api/cheques"},
            {"GET","CUSTOMER","/api/fixed-deposits"},
            {"GET","CUSTOMER","/api/fixed-deposits/7"},
            {"GET","CUSTOMER","/api/loans/7"},
            {"GET","CUSTOMER","/api/loans/7/installments"},
            {"GET","CUSTOMER","/api/cards/7"},
            {"GET","CUSTOMER","/api/cards/7/transactions"},
            {"POST","CUSTOMER","/api/cheque-books"},
            {"POST","CUSTOMER","/api/cheques/7/stop"},
            {"POST","CUSTOMER","/api/fixed-deposits"},
            {"POST","CUSTOMER","/api/fixed-deposits/7/premature-closure"},
            {"POST","CUSTOMER","/api/loans"},
            {"POST","CUSTOMER","/api/loans/7/installments/7/pay"},
            {"POST","CUSTOMER","/api/cards/7/activate"},
            {"POST","CUSTOMER","/api/cards/7/block"},
            {"POST","CUSTOMER","/api/cards/7/debit-purchases"},
            {"POST","CUSTOMER","/api/cards/7/credit-purchases"},
            {"POST","CUSTOMER","/api/cards/7/credit-repayments"}};
        for(var route:routes){
            var method=org.springframework.http.HttpMethod.valueOf(route[0]);
            mvc.perform(request(method,route[2])).andExpect(status().isUnauthorized());
            mvc.perform(request(method,route[2]).with(jwt().authorities(new SimpleGrantedAuthority("ROLE_"+route[1])))).andExpect(status().isOk());
            String other=route[1].equals("ADMIN")?"CUSTOMER":"ADMIN";
            mvc.perform(request(method,route[2]).with(jwt().authorities(new SimpleGrantedAuthority("ROLE_"+other)))).andExpect(status().isForbidden());
        }
        mvc.perform(get("/api/unknown").with(jwt().authorities(new SimpleGrantedAuthority("ROLE_ADMIN")))).andExpect(status().isForbidden());
        mvc.perform(delete("/api/cards/7").with(jwt().authorities(new SimpleGrantedAuthority("ROLE_CUSTOMER")))).andExpect(status().isForbidden());
    }
}
