package com.bank.loan;

import java.math.BigDecimal;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class LoanScheduleCalculatorTest {
    private static final LocalDate START=LocalDate.of(2024,1,31);
    @Test void zeroRateFinalInstallmentClearsRounding(){
        var rows=LoanScheduleCalculator.schedule(new BigDecimal("1000"),BigDecimal.ZERO,3,START);
        assertEquals(new BigDecimal("333.33"),rows.get(0).amount());
        assertEquals(new BigDecimal("333.34"),rows.get(2).amount());
        assertEquals(new BigDecimal("0.00"),rows.get(2).remaining());
        assertEquals(LocalDate.of(2024,2,29),rows.get(0).dueDate());
        assertEquals(LocalDate.of(2024,3,31),rows.get(1).dueDate());
    }
    @Test void reducingBalanceReconcilesPrincipalAndInterest(){
        var rows=LoanScheduleCalculator.schedule(new BigDecimal("100000"),new BigDecimal("12"),12,START);
        assertEquals(12,rows.size());
        assertEquals(new BigDecimal("8884.88"),rows.getFirst().amount());
        assertEquals(new BigDecimal("1000.00"),rows.getFirst().interest());
        assertEquals(new BigDecimal("100000.00"),rows.stream().map(LoanScheduleCalculator.Installment::principal).reduce(BigDecimal.ZERO,BigDecimal::add));
        assertEquals(new BigDecimal("0.00"),rows.getLast().remaining());
        for(var row:rows){
            assertEquals(row.principal().add(row.interest()),row.amount());
            assertTrue(row.principal().signum()>0);
        }
    }
    @Test void rejectsUnrepresentableInstallments(){
        assertThrows(IllegalArgumentException.class,()->LoanScheduleCalculator.schedule(new BigDecimal("0.01"),BigDecimal.ZERO,12,START));
        assertThrows(IllegalArgumentException.class,()->LoanScheduleCalculator.schedule(BigDecimal.ONE,BigDecimal.ZERO,1,null));
    }
}
