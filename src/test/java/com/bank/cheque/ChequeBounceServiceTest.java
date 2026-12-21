package com.bank.cheque;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class ChequeBounceServiceTest {
    private final JdbcTemplate jdbc=mock(JdbcTemplate.class);
    private final ChequeBounceService service=new ChequeBounceService(jdbc);
    private static final String UPDATE="UPDATE cheques SET status='BOUNCED',version=version+1 WHERE id=? AND status='PRESENTED'";
    private void status(String... values){
        when(jdbc.query(anyString(),org.mockito.ArgumentMatchers.<RowMapper<String>>any(),eq(1L))).thenReturn(List.of(values));
    }
    @Test void returnsPresentedCheque(){
        status("PRESENTED");
        when(jdbc.update(UPDATE,1L)).thenReturn(1);
        service.bounce(1L);
        verify(jdbc).update(UPDATE,1L);
    }
    @Test void duplicateReturnIsIdempotent(){
        status("BOUNCED");
        service.bounce(1L);
        verify(jdbc,never()).update(UPDATE,1L);
    }
    @Test void rejectsInvalidStates(){
        for(String state:List.of("CLEARED","UNUSED","STOPPED")){
            status(state);
            assertEquals(HttpStatus.CONFLICT,assertThrows(ResponseStatusException.class,()->service.bounce(1L)).getStatusCode());
        }
        verify(jdbc,never()).update(UPDATE,1L);
    }
    @Test void missingChequeReturnsNotFound(){
        status();
        assertEquals(HttpStatus.NOT_FOUND,assertThrows(ResponseStatusException.class,()->service.bounce(1L)).getStatusCode());
    }
    @Test void failedConditionalUpdateIsRejected(){
        status("PRESENTED");
        when(jdbc.update(UPDATE,1L)).thenReturn(0);
        assertThrows(IllegalStateException.class,()->service.bounce(1L));
    }
}
