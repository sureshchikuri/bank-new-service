package com.bank.loan;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class LoanEmiCalculatorTest {
    @Test void standardReducingBalance(){
        assertEquals(new BigDecimal("8884.88"),LoanEmiCalculator.monthly(new BigDecimal("100000"),new BigDecimal("12"),12));
    }
    @Test void zeroRate(){
        assertEquals(new BigDecimal("333.33"),LoanEmiCalculator.monthly(new BigDecimal("1000"),BigDecimal.ZERO,3));
    }
    @Test void oneMonth(){
        assertEquals(new BigDecimal("1010.00"),LoanEmiCalculator.monthly(new BigDecimal("1000"),new BigDecimal("12"),1));
    }
    @Test void invalidTerms(){
        assertThrows(IllegalArgumentException.class,()->LoanEmiCalculator.monthly(BigDecimal.ZERO,BigDecimal.ONE,12));
        assertThrows(IllegalArgumentException.class,()->LoanEmiCalculator.monthly(BigDecimal.ONE,new BigDecimal("-1"),12));
        assertThrows(IllegalArgumentException.class,()->LoanEmiCalculator.monthly(BigDecimal.ONE,BigDecimal.ONE,0));
        assertThrows(IllegalArgumentException.class,()->LoanEmiCalculator.monthly(new BigDecimal("1.001"),BigDecimal.ONE,12));
    }
}
