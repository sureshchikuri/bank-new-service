package com.bank.deposit;

import java.time.LocalDate;
import java.util.List;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class FixedDepositMaturitySchedulerTest {
    private final JdbcTemplate jdbc=mock(JdbcTemplate.class);
    private final FixedDepositMaturityService maturity=mock(FixedDepositMaturityService.class);
    private final FixedDepositMaturityScheduler scheduler=new FixedDepositMaturityScheduler(jdbc,maturity);
    private final LocalDate date=LocalDate.of(2028,1,1);
    @Test void emptyWorkloadDoesNotSettle(){
        when(jdbc.query(anyString(),org.mockito.ArgumentMatchers.<RowMapper<FixedDepositMaturityScheduler.Candidate>>any(),
            eq(date),eq(0L),eq(100))).thenReturn(List.of());
        assertEquals(new FixedDepositMaturityScheduler.BatchResult(0,0),scheduler.process(date));
        verifyNoInteractions(maturity);
    }
    @Test void continuesAfterFailureAndAdvancesCursor(){
        var first=IntStream.rangeClosed(1,100).mapToObj(i->new FixedDepositMaturityScheduler.Candidate(i,42)).toList();
        when(jdbc.query(anyString(),org.mockito.ArgumentMatchers.<RowMapper<FixedDepositMaturityScheduler.Candidate>>any(),
            eq(date),eq(0L),eq(100))).thenReturn(first);
        when(jdbc.query(anyString(),org.mockito.ArgumentMatchers.<RowMapper<FixedDepositMaturityScheduler.Candidate>>any(),
            eq(date),eq(100L),eq(100))).thenReturn(List.of(new FixedDepositMaturityScheduler.Candidate(101,43)));
        when(maturity.settle(42,1,date)).thenThrow(new IllegalStateException("Blocked account"));
        assertEquals(new FixedDepositMaturityScheduler.BatchResult(100,1),scheduler.process(date));
        verify(maturity,times(101)).settle(anyLong(),anyLong(),eq(date));
        verify(maturity).settle(43,101,date);
        verify(jdbc).query(argThat(sql->sql.contains("f.status='ACTIVE'") && sql.contains("f.matures_on<=?") && sql.contains("f.id>?")),
            org.mockito.ArgumentMatchers.<RowMapper<FixedDepositMaturityScheduler.Candidate>>any(),eq(date),eq(100L),eq(100));
    }
}
