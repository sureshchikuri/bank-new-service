package com.bank.deposit;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

@Service
public class ApprovedFixedDepositRateService {
    private final JdbcTemplate jdbc;

    public ApprovedFixedDepositRateService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public record Quote(long rateCardId, String policyVersion, BigDecimal annualRate) {}

    public Quote quote(BigDecimal principal, LocalDate opening, LocalDate maturity) {
        FixedDepositPolicy.validate(principal, opening, maturity);
        long days = ChronoUnit.DAYS.between(opening, maturity);
        var quotes = jdbc.query("""
            SELECT c.id, c.policy_version, b.annual_rate
            FROM fixed_deposit_rate_cards c
            JOIN fixed_deposit_rate_bands b ON b.rate_card_id = c.id
            WHERE c.approval_status = 'APPROVED'
              AND c.effective_from <= ? AND c.effective_until_exclusive > ?
              AND b.minimum_days <= ? AND b.maximum_days >= ?
              AND (SELECT COUNT(*) FROM fixed_deposit_rate_cards a
                   WHERE a.approval_status = 'APPROVED'
                     AND a.effective_from <= ? AND a.effective_until_exclusive > ?) = 1
            """, (rs, n) -> new Quote(rs.getLong("id"), rs.getString("policy_version"),
                    rs.getBigDecimal("annual_rate")), opening, opening, days, days, opening, opening);
        if (quotes.size() != 1) {
            throw new IllegalStateException("No unambiguous approved fixed deposit rate");
        }
        return quotes.get(0);
    }
}
