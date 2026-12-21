package com.bank.cheque;

import com.bank.ledger.LedgerService;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class ChequeSettlementServiceTest {
    private final JdbcTemplate jdbc=mock(JdbcTemplate.class);
    private final LedgerService ledger=mock(LedgerService.class);
    private final ChequeSettlementService service=new ChequeSettlementService(jdbc,ledger);
    @Test void rejectsInvalidAmountsBeforeDatabaseAccess(){
        for(BigDecimal amount:List.of(BigDecimal.ZERO,new BigDecimal("-1"),new BigDecimal("1.001"),new BigDecimal("100000000000000000.00"))){
            assertEquals(HttpStatus.BAD_REQUEST,assertThrows(ResponseStatusException.class,()->service.clear(1L,2L,amount)).getStatusCode());
        }
        assertEquals(HttpStatus.BAD_REQUEST,assertThrows(ResponseStatusException.class,()->service.clear(1L,2L,null)).getStatusCode());
        verifyNoInteractions(jdbc,ledger);
    }
    @Test void rejectsUnknownPrincipal(){
        when(jdbc.query(eq("SELECT id FROM bank_users WHERE id=? FOR UPDATE"),org.mockito.ArgumentMatchers.<RowMapper<Long>>any(),eq(1L))).thenReturn(List.of());
        assertEquals(HttpStatus.FORBIDDEN,assertThrows(ResponseStatusException.class,()->service.clear(1L,2L,BigDecimal.ONE)).getStatusCode());
        verifyNoInteractions(ledger);
    }
    @Test void rejectsMissingChequeWithoutPosting(){
        when(jdbc.query(eq("SELECT id FROM bank_users WHERE id=? FOR UPDATE"),org.mockito.ArgumentMatchers.<RowMapper<Long>>any(),eq(1L))).thenReturn(List.of(1L));
        assertEquals(HttpStatus.NOT_FOUND,assertThrows(ResponseStatusException.class,()->service.clear(1L,2L,BigDecimal.ONE)).getStatusCode());
        verifyNoInteractions(ledger);
    }
}
