package com.bank.loan;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class LoanTest {
    private Loan loan(){return new Loan(1,Loan.Type.HOME,new BigDecimal("100000"),120);}
    @Test void startsAppliedWithoutRate(){
        var loan=loan();
        assertEquals(Loan.Status.APPLIED,loan.getStatus());
        assertNull(loan.getAnnualRate());
        assertEquals(new BigDecimal("100000.00"),loan.getPrincipal());
    }
    @Test void approvalRecordsRateOnce(){
        var loan=loan();
        loan.approve(new BigDecimal("8.125"));
        assertEquals(Loan.Status.APPROVED,loan.getStatus());
        assertEquals(new BigDecimal("8.1250"),loan.getAnnualRate());
        assertThrows(IllegalStateException.class,()->loan.approve(BigDecimal.ZERO));
        assertThrows(IllegalStateException.class,loan::reject);
    }
    @Test void rejectionIsTerminalForDecision(){
        var loan=loan();loan.reject();
        assertEquals(Loan.Status.REJECTED,loan.getStatus());
        assertNull(loan.getAnnualRate());
        assertThrows(IllegalStateException.class,()->loan.approve(BigDecimal.ZERO));
    }
    @Test void rejectsInvalidApplications(){
        assertThrows(IllegalArgumentException.class,()->new Loan(0,Loan.Type.HOME,BigDecimal.ONE,12));
        assertThrows(IllegalArgumentException.class,()->new Loan(1,Loan.Type.HOME,new BigDecimal("1.001"),12));
        assertThrows(IllegalArgumentException.class,()->new Loan(1,Loan.Type.HOME,BigDecimal.ZERO,12));
        assertThrows(IllegalArgumentException.class,()->new Loan(1,Loan.Type.HOME,BigDecimal.ONE,601));
    }
    @Test void rejectsInvalidRatesWithoutChangingStatus(){
        var loan=loan();
        assertThrows(IllegalArgumentException.class,()->loan.approve(new BigDecimal("100.01")));
        assertThrows(IllegalArgumentException.class,()->loan.approve(new BigDecimal("-1")));
        assertThrows(IllegalArgumentException.class,()->loan.approve(new BigDecimal("8.12345")));
        assertEquals(Loan.Status.APPLIED,loan.getStatus());
    }
}
