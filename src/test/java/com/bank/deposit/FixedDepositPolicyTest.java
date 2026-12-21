package com.bank.deposit;

import java.math.BigDecimal;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;

class FixedDepositPolicyTest {
    private final LocalDate start = LocalDate.of(2026,12,21);
    @Test void acceptsBoundaries() {
        assertDoesNotThrow(() -> FixedDepositPolicy.validate(new BigDecimal("1000"),start,start.plusDays(7)));
        assertDoesNotThrow(() -> FixedDepositPolicy.validate(new BigDecimal("10000000"),start,start.plusYears(10)));
    }
    @Test void rejectsInvalidTenure() {
        assertThrows(ResponseStatusException.class, () -> FixedDepositPolicy.validate(new BigDecimal("1000"),start,start.plusDays(6)));
        assertThrows(ResponseStatusException.class, () -> FixedDepositPolicy.validate(new BigDecimal("1000"),start,start.plusYears(10).plusDays(1)));
    }
    @Test void rejectsInvalidAmounts() {
        for (String amount : new String[]{"999.99","10000000.01","1000.001","-1"})
            assertThrows(ResponseStatusException.class, () -> FixedDepositPolicy.validate(new BigDecimal(amount),start,start.plusDays(7)));
    }
}
