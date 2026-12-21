package com.bank.cheque;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class ChequePresentationServiceTest {
    private final JdbcTemplate jdbc=mock(JdbcTemplate.class);
    private final ChequePresentationService service=new ChequePresentationService(jdbc);
    private void status(List<String> statuses){
        when(jdbc.query(anyString(),org.mockito.ArgumentMatchers.<RowMapper<String>>any(),eq(1L))).thenReturn(statuses);
    }
    @Test void presentsUnused(){
        status(List.of("UNUSED"));
        service.present(1L);
        verify(jdbc).update("UPDATE cheques SET status='PRESENTED',version=version+1 WHERE id=?",1L);
    }
    @Test void repeatedPresentationDoesNotUpdate(){
        status(List.of("PRESENTED"));
        service.present(1L);
        verify(jdbc,never()).update(anyString(),eq(1L));
    }
    @Test void stoppedChequeCannotBePresented(){
        status(List.of("STOPPED"));
        assertEquals(HttpStatus.CONFLICT,assertThrows(ResponseStatusException.class,()->service.present(1L)).getStatusCode());
        verify(jdbc,never()).update(anyString(),eq(1L));
    }
    @Test void missingChequeReturnsNotFound(){
        status(List.of());
        assertEquals(HttpStatus.NOT_FOUND,assertThrows(ResponseStatusException.class,()->service.present(1L)).getStatusCode());
    }
}
