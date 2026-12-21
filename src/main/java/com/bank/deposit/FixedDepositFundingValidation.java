package com.bank.deposit;

import java.math.BigDecimal;
import java.time.LocalDate;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class FixedDepositFundingValidation {
    private final JdbcTemplate jdbc;
    private final ApprovedFixedDepositRateService rates;

    public FixedDepositFundingValidation(JdbcTemplate jdbc, ApprovedFixedDepositRateService rates) {
        this.jdbc = jdbc;
        this.rates = rates;
    }

    public record Funding(long accountId, BigDecimal availableBalance,
                          ApprovedFixedDepositRateService.Quote quote) {}

    // Internal operation: caller must derive userId from authenticated identity
    // and complete the funding and ledger writes in the same transaction.
    @Transactional(propagation = Propagation.MANDATORY)
    public Funding lockAndValidate(long userId, long accountId, BigDecimal principal,
                                   LocalDate opening, LocalDate maturity) {
        if (userId <= 0 || accountId <= 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        FixedDepositPolicy.validate(principal, opening, maturity);
        var balances = jdbc.query("""
            SELECT a.balance FROM bank_accounts a
            JOIN customers c ON c.id = a.customer_id
            WHERE a.id = ? AND c.user_id = ? AND a.status = 'ACTIVE'
            FOR UPDATE
            """, (rs, n) -> rs.getBigDecimal(1), accountId, userId);
        if (balances.size() != 1) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        var balance = balances.get(0);
        if (balance.compareTo(principal) < 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Insufficient funds");
        }
        return new Funding(accountId, balance, rates.quote(principal, opening, maturity));
    }
}
