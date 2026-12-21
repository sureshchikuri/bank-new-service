package com.bank.deposit;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class FixedDepositFundingValidationTest {
    private final JdbcTemplate jdbc=mock(JdbcTemplate.class);
    private final ApprovedFixedDepositRateService rates=mock(ApprovedFixedDepositRateService.class);
    private final FixedDepositFundingValidation service=new FixedDepositFundingValidation(jdbc,rates);
    private final LocalDate opening=LocalDate.of(2090,1,1), maturity=opening.plusDays(30);
    private final BigDecimal principal=new BigDecimal("1000.00");

    private void balances(List<BigDecimal> values) {
        when(jdbc.query(anyString(),org.mockito.ArgumentMatchers.<RowMapper<BigDecimal>>any(),eq(2L),eq(1L))).thenReturn(values);
    }
    @Test void invalidAmountDoesNotAccessDatabase() {
        assertEquals(400,assertThrows(ResponseStatusException.class,
            ()->service.lockAndValidate(1,2,BigDecimal.ONE,opening,maturity)).getStatusCode().value());
        verifyNoInteractions(jdbc,rates);
    }
    @Test void missingOrForeignAccountIsRejected() {
        balances(List.of());
        assertEquals(404,assertThrows(ResponseStatusException.class,
            ()->service.lockAndValidate(1,2,principal,opening,maturity)).getStatusCode().value());
        verifyNoInteractions(rates);
    }
    @Test void insufficientBalanceIsRejected() {
        balances(List.of(new BigDecimal("999.99")));
        assertEquals(409,assertThrows(ResponseStatusException.class,
            ()->service.lockAndValidate(1,2,principal,opening,maturity)).getStatusCode().value());
        verifyNoInteractions(rates);
    }
    @Test void exactBalanceUsesApprovedQuote() {
        balances(List.of(principal));
        var quote=new ApprovedFixedDepositRateService.Quote(3,"test",new BigDecimal("4.1250"));
        when(rates.quote(principal,opening,maturity)).thenReturn(quote);
        var funding=service.lockAndValidate(1,2,principal,opening,maturity);
        assertEquals(2L,funding.accountId());
        assertEquals(principal,funding.availableBalance());
        assertEquals(quote,funding.quote());
        verify(rates).quote(principal,opening,maturity);
    }
    @Test void missingApprovedRateFailsClosed() {
        balances(List.of(principal));
        when(rates.quote(principal,opening,maturity)).thenThrow(new IllegalStateException("No approved rate"));
        assertThrows(IllegalStateException.class,()->service.lockAndValidate(1,2,principal,opening,maturity));
    }
}
