package com.bank.cheque;

import com.bank.ledger.LedgerService;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@SpringJUnitConfig(ChequeMethodSecurityTest.Config.class)
class ChequeMethodSecurityTest {
    @Configuration
    @EnableMethodSecurity
    static class Config {
        @Bean JdbcTemplate jdbc(){return mock(JdbcTemplate.class);}
        @Bean LedgerService ledger(){return mock(LedgerService.class);}
        @Bean ChequeSettlementService settlement(JdbcTemplate jdbc,LedgerService ledger){return new ChequeSettlementService(jdbc,ledger);}
        @Bean ChequePresentationService presentation(JdbcTemplate jdbc){return new ChequePresentationService(jdbc);}
        @Bean ChequeBounceService bounce(JdbcTemplate jdbc){return new ChequeBounceService(jdbc);}
    }
    @Autowired ChequeSettlementService settlement;
    @Autowired ChequePresentationService presentation;
    @Autowired ChequeBounceService bounce;
    @Autowired JdbcTemplate jdbc;
    @Autowired LedgerService ledger;
    @org.junit.jupiter.api.BeforeEach
    void clearInitializationInteractions(){clearInvocations(jdbc,ledger);}
    @Test @WithMockUser(roles="CUSTOMER")
    void customerCannotPerformAdministratorChequeOperations(){
        assertThrows(AccessDeniedException.class,()->settlement.clear(1L,2L,BigDecimal.TEN));
        assertThrows(AccessDeniedException.class,()->presentation.present(2L));
        assertThrows(AccessDeniedException.class,()->bounce.bounce(2L));
        verifyNoInteractions(jdbc,ledger);
    }
    @Test @WithMockUser(roles="ADMIN")
    void administratorReachesSettlementValidation(){
        var error=assertThrows(org.springframework.web.server.ResponseStatusException.class,()->settlement.clear(1L,2L,BigDecimal.ZERO));
        assertEquals(400,error.getStatusCode().value());
        verifyNoInteractions(jdbc,ledger);
    }
}
