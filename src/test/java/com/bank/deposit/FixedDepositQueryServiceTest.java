package com.bank.deposit;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class FixedDepositQueryServiceTest {
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final FixedDepositQueryService service = new FixedDepositQueryService(jdbc);

    @Test
    void invalidPaginationDoesNotQueryDatabase() {
        assertEquals(HttpStatus.BAD_REQUEST, assertThrows(ResponseStatusException.class,
            () -> service.list(10L, -1L, 50)).getStatusCode());
        assertThrows(ResponseStatusException.class, () -> service.list(10L, 0L, 0));
        assertThrows(ResponseStatusException.class, () -> service.list(10L, 0L, 101));
        verifyNoInteractions(jdbc);
    }

    @Test
    void listScopesQueryToCustomerAndCursor() {
        when(jdbc.query(anyString(), org.mockito.ArgumentMatchers.<RowMapper<FixedDepositQueryService.Deposit>>any(),
            eq(10L), eq(5L), eq(100))).thenReturn(List.of());
        assertTrue(service.list(10L, 5L, 100).isEmpty());
        verify(jdbc).query(argThat(sql -> sql.contains("c.user_id=?") &&
            sql.contains("f.id>? ORDER BY f.id LIMIT ?")),
            org.mockito.ArgumentMatchers.<RowMapper<FixedDepositQueryService.Deposit>>any(),
            eq(10L), eq(5L), eq(100));
    }

    @Test
    void inaccessibleDepositReturnsNotFound() {
        when(jdbc.query(anyString(), org.mockito.ArgumentMatchers.<RowMapper<FixedDepositQueryService.Deposit>>any(),
            eq(10L), eq(99L))).thenReturn(List.of());
        assertEquals(HttpStatus.NOT_FOUND, assertThrows(ResponseStatusException.class,
            () -> service.get(10L, 99L)).getStatusCode());
        verify(jdbc).query(argThat(sql -> sql.contains("c.user_id=?") && sql.contains("f.id=?")),
            org.mockito.ArgumentMatchers.<RowMapper<FixedDepositQueryService.Deposit>>any(),
            eq(10L), eq(99L));
    }
}
