package com.bank.account;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class BankAccountPostingTest {
    private final BankAccount account = new BankAccount(1L,"123456789012",BankAccount.Type.SAVINGS);
    @Test void creditsAndDebitsPreservePrecision() {
        account.post(new BigDecimal("100.25"));
        account.post(new BigDecimal("-20.10"));
        assertEquals(new BigDecimal("80.15"),account.getBalance());
    }
    @Test void insufficientFundsLeaveBalanceUnchanged() {
        account.post(new BigDecimal("10.00"));
        assertThrows(IllegalStateException.class,()->account.post(new BigDecimal("-10.01")));
        assertEquals(new BigDecimal("10.00"),account.getBalance());
    }
    @Test void frozenAccountRejectsPosting() {
        account.changeStatus(BankAccount.Status.FROZEN);
        assertThrows(IllegalStateException.class,()->account.post(BigDecimal.ONE));
        assertEquals(new BigDecimal("0.00"),account.getBalance());
    }
    @Test void fractionalCentRejectedWithoutMutation() {
        assertThrows(ArithmeticException.class,()->account.post(new BigDecimal("0.001")));
        assertEquals(new BigDecimal("0.00"),account.getBalance());
    }
    @Test void closedAccountRejectsPosting() {
        account.changeStatus(BankAccount.Status.CLOSED);
        assertThrows(IllegalStateException.class,()->account.post(BigDecimal.ONE));
    }
}
