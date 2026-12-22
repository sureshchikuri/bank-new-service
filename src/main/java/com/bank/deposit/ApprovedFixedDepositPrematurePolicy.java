package com.bank.deposit;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

@Service
public class ApprovedFixedDepositPrematurePolicy {
    private final JdbcTemplate jdbc;
    public ApprovedFixedDepositPrematurePolicy(JdbcTemplate jdbc){this.jdbc=jdbc;}
    public record Terms(BigDecimal applicableRate,BigDecimal penaltyPoints){}
    // Internal caller must supply the stored contract card and dates, not customer input.
    public Terms terms(long cardId,LocalDate opened,LocalDate closure){
        if(cardId<=0 || opened==null || closure==null || closure.isBefore(opened))
            throw new IllegalArgumentException("Invalid contract policy reference");
        long days=ChronoUnit.DAYS.between(opened,closure);
        var penalties=jdbc.query("""
            SELECT premature_penalty_points FROM fixed_deposit_rate_cards
            WHERE id=? AND approval_status='APPROVED'
              AND effective_from<=? AND effective_until_exclusive>?
              AND premature_penalty_points IS NOT NULL
            """,(rs,n)->rs.getBigDecimal(1),cardId,opened,opened);
        if(penalties.size()!=1)throw new IllegalStateException("No approved premature closure penalty");
        if(days<7)return new Terms(BigDecimal.ZERO,penalties.getFirst());
        var rates=jdbc.query("""
            SELECT annual_rate FROM fixed_deposit_rate_bands
            WHERE rate_card_id=? AND minimum_days<=? AND maximum_days>=?
            """,(rs,n)->rs.getBigDecimal(1),cardId,days,days);
        if(rates.size()!=1)throw new IllegalStateException("No unambiguous original shorter-tenure rate");
        return new Terms(rates.getFirst(),penalties.getFirst());
    }
}
