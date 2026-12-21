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

    private void cheque(String state,Long transaction,BigDecimal amount){
        when(jdbc.query(eq("SELECT id FROM bank_users WHERE id=? FOR UPDATE"),org.mockito.ArgumentMatchers.<RowMapper<Long>>any(),eq(1L))).thenReturn(List.of(1L));
        when(jdbc.query(startsWith("SELECT b.account_id"),org.mockito.ArgumentMatchers.<RowMapper<Object>>any(),eq(2L))).thenAnswer(inv->{
            java.sql.ResultSet rs=mock(java.sql.ResultSet.class);
            when(rs.getLong(1)).thenReturn(3L);
            when(rs.getString(2)).thenReturn(state);
            when(rs.getObject(3,Long.class)).thenReturn(transaction);
            when(rs.getBigDecimal(4)).thenReturn(amount);
            RowMapper<?> mapper=inv.getArgument(1);
            return List.of(mapper.mapRow(rs,0));
        });
    }
    @Test void replayReturnsOriginalReceipt(){
        cheque("CLEARED",4L,new BigDecimal("10.00"));
        assertEquals(4L,service.clear(1L,2L,BigDecimal.TEN).transactionId());
        verifyNoInteractions(ledger);
    }
    @Test void differentAmountCannotReplay(){
        cheque("CLEARED",4L,new BigDecimal("10.00"));
        assertEquals(HttpStatus.CONFLICT,assertThrows(ResponseStatusException.class,()->service.clear(1L,2L,BigDecimal.ONE)).getStatusCode());
        verifyNoInteractions(ledger);
    }
    @Test void ledgerRejectionDoesNotMarkCleared(){
        cheque("PRESENTED",null,null);
        when(ledger.cash(eq(1L),eq(LedgerService.Operation.WITHDRAW),eq(3L),eq(new BigDecimal("10.00")),anyString())).thenThrow(new ResponseStatusException(HttpStatus.CONFLICT));
        assertEquals(HttpStatus.CONFLICT,assertThrows(ResponseStatusException.class,()->service.clear(1L,2L,BigDecimal.TEN)).getStatusCode());
        verify(jdbc,never()).update(startsWith("UPDATE cheques"),any(),any(),any());
    }
}
