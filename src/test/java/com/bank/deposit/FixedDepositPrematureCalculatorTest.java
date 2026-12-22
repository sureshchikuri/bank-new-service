package com.bank.deposit;

import java.math.BigDecimal;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FixedDepositPrematureCalculatorTest {
    private final LocalDate opened=LocalDate.of(2028,1,1);
    private final LocalDate maturity=opened.plusYears(2);
    private FixedDepositPrematureCalculator.Quote quote(String contract,String applicable,String penalty,LocalDate closure){
        return FixedDepositPrematureCalculator.quote(new BigDecimal("10000.00"),
            new BigDecimal(contract),new BigDecimal(applicable),new BigDecimal(penalty),opened,maturity,closure);
    }
    @Test void usesLowerApplicableRateLessPenalty(){
        var q=quote("8","5","1",opened.plusYears(1));
        assertEquals(new BigDecimal("4.0000"),q.effectiveAnnualRate());
        assertEquals(new BigDecimal("406.04"),q.interest());
        assertEquals(new BigDecimal("10406.04"),q.payout());
    }
    @Test void capsRateAtContractedRate(){
        assertEquals(new BigDecimal("5.0000"),quote("6","8","1",opened.plusYears(1)).effectiveAnnualRate());
    }
    @Test void penaltyCannotReducePrincipal(){
        var q=quote("5","0.5","1",opened.plusYears(1));
        assertEquals(new BigDecimal("0.0000"),q.effectiveAnnualRate());
        assertEquals(new BigDecimal("10000.00"),q.payout());
    }
    @Test void noInterestBeforeSevenDays(){
        for(int days=0;days<7;days++)
            assertEquals(new BigDecimal("10000.00"),quote("8","5","1",opened.plusDays(days)).payout());
        assertTrue(quote("8","5","1",opened.plusDays(7)).interest().signum()>0);
    }
    @Test void rejectsInvalidDates(){
        assertThrows(IllegalArgumentException.class,()->quote("8","5","1",opened.minusDays(1)));
        assertThrows(IllegalArgumentException.class,()->quote("8","5","1",maturity));
        assertThrows(IllegalArgumentException.class,()->quote("8","5","1",maturity.plusDays(1)));
    }
    @Test void rejectsInvalidRates(){
        assertThrows(IllegalArgumentException.class,()->quote("8","5","-1",opened.plusYears(1)));
        assertThrows(IllegalArgumentException.class,()->quote("101","5","1",opened.plusYears(1)));
        assertThrows(IllegalArgumentException.class,()->quote("8","5.12345","1",opened.plusYears(1)));
    }
}
