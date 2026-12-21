package com.bank.deposit;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FixedDepositRateCardTest {
    private final LocalDate start = LocalDate.of(2026, 12, 21);
    private final BigDecimal principal = new BigDecimal("1000");
    private FixedDepositRateCard.Band band(long min, long max, String rate) {
        return new FixedDepositRateCard.Band(min, max, new BigDecimal(rate));
    }
    private FixedDepositRateCard card() {
        return new FixedDepositRateCard("test-v1", start, start.plusMonths(1),
                List.of(band(7, 30, "3.00"), band(31, 365, "5.00")));
    }
    @Test void selectsBoundaryRates() {
        assertEquals(new BigDecimal("3.00"), card().rateFor(principal,start,start.plusDays(30)));
        assertEquals(new BigDecimal("5.00"), card().rateFor(principal,start,start.plusDays(31)));
    }
    @Test void rejectsMissingOrExpiredRates() {
        assertThrows(IllegalStateException.class, () -> card().rateFor(principal,start,start.plusDays(366)));
        assertThrows(IllegalStateException.class, () -> card().rateFor(principal,start.plusMonths(1),start.plusMonths(1).plusDays(7)));
    }
    @Test void rejectsOverlappingBands() {
        assertThrows(IllegalArgumentException.class, () -> new FixedDepositRateCard("test",start,start.plusDays(1),
                List.of(band(7,30,"3"),band(30,60,"4"))));
    }
}
