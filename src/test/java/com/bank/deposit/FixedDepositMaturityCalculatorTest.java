package com.bank.deposit;

import java.math.BigDecimal;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FixedDepositMaturityCalculatorTest {
    private final LocalDate start=LocalDate.of(2028,1,1);
    private BigDecimal payout(String principal,String rate,LocalDate end){
        return FixedDepositMaturityCalculator.payout(new BigDecimal(principal),new BigDecimal(rate),start,end);
    }
    @Test void compoundsFourQuarters(){
        assertEquals(new BigDecimal("10824.32"),payout("10000","8",start.plusYears(1)));
    }
    @Test void proratesPartialQuarterIncludingLeapDay(){
        assertEquals(new BigDecimal("10098.90"),payout("10000","8",start.plusDays(45)));
    }
    @Test void zeroRateReturnsPrincipal(){
        assertEquals(new BigDecimal("1000.00"),payout("1000","0",start.plusYears(10)));
    }
    @Test void roundsOnlyFinalPayout(){
        assertEquals(new BigDecimal("1012.35"),payout("1000","4.938",start.plusMonths(3)));
    }
    @Test void rejectsInvalidRateAndTenure(){
        assertThrows(IllegalArgumentException.class,()->payout("1000","-1",start.plusMonths(3)));
        assertThrows(IllegalArgumentException.class,()->payout("1000","101",start.plusMonths(3)));
        assertThrows(IllegalArgumentException.class,()->payout("1000","4.12345",start.plusMonths(3)));
        assertThrows(org.springframework.web.server.ResponseStatusException.class,()->payout("1000","8",start.plusDays(6)));
    }
    @Test void monthEndAnniversariesRemainAnchored(){
        var opened=LocalDate.of(2028,1,31);
        assertEquals(new BigDecimal("10404.00"),FixedDepositMaturityCalculator.payout(
            new BigDecimal("10000"),new BigDecimal("8"),opened,opened.plusMonths(6)));
    }
}
