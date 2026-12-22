package com.bank.loan;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class LoanApplicationServiceTest {
    private final JdbcTemplate jdbc=mock(JdbcTemplate.class);
    private final LoanRepository loans=mock(LoanRepository.class);
    private final ApprovedLoanPolicyService policies=mock(ApprovedLoanPolicyService.class);
    private final LoanApplicationService service=new LoanApplicationService(jdbc,loans,policies);
    private final LocalDate date=LocalDate.of(2026,1,1);
    private final BigDecimal amount=new BigDecimal("100000");
    @Test void rejectsUnknownCustomer(){
        when(jdbc.query(anyString(),org.mockito.ArgumentMatchers.<RowMapper<Long>>any(),eq(1L))).thenReturn(List.of());
        assertEquals(403,assertThrows(ResponseStatusException.class,()->service.apply(1,2,Loan.Type.HOME,amount,12,date)).getStatusCode().value());
        verifyNoInteractions(loans,policies);
    }
    private void owned(){
        when(jdbc.query(anyString(),org.mockito.ArgumentMatchers.<RowMapper<Long>>any(),eq(1L))).thenReturn(List.of(1L));
        when(jdbc.query(anyString(),org.mockito.ArgumentMatchers.<RowMapper<Long>>any(),eq(2L),eq(1L))).thenReturn(List.of(2L));
    }
    @Test void rejectsForeignOrInactiveAccount(){
        owned();
        when(jdbc.query(anyString(),org.mockito.ArgumentMatchers.<RowMapper<Long>>any(),eq(2L),eq(1L))).thenReturn(List.of());
        assertEquals(404,assertThrows(ResponseStatusException.class,()->service.apply(1,2,Loan.Type.HOME,amount,12,date)).getStatusCode().value());
        verifyNoInteractions(loans,policies);
    }
    @Test void rejectsMissingPolicy(){
        owned();
        when(policies.quote(Loan.Type.HOME,amount,12,date)).thenThrow(new IllegalStateException());
        assertEquals(409,assertThrows(ResponseStatusException.class,()->service.apply(1,2,Loan.Type.HOME,amount,12,date)).getStatusCode().value());
        verifyNoInteractions(loans);
    }
    @Test void savesOnlyAppliedLoanWithoutRateCommitment(){
        owned();
        when(policies.quote(Loan.Type.HOME,amount,12,date)).thenReturn(new ApprovedLoanPolicyService.Quote(3,"test",new BigDecimal("8")));
        Loan saved=mock(Loan.class);
        when(saved.getId()).thenReturn(9L);
        when(loans.saveAndFlush(any(Loan.class))).thenAnswer(invocation->{
            Loan loan=invocation.getArgument(0);
            assertEquals(Loan.Status.APPLIED,loan.getStatus());
            assertNull(loan.getAnnualRate());
            assertEquals(2L,loan.getAccountId().longValue());
            return saved;
        });
        assertEquals(9L,service.apply(1,2,Loan.Type.HOME,amount,12,date));
    }
}
