package com.bank.deposit;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;

/** Proposed callable retail convention: lower of contracted and applicable
 * shorter-tenure rate, less an explicitly supplied penalty in percentage points.
 * No interest for closure before seven days. Requires bank policy approval.
 */
public final class FixedDepositPrematureCalculator {
    private FixedDepositPrematureCalculator(){}
    public record Quote(BigDecimal effectiveAnnualRate,BigDecimal interest,BigDecimal payout){}
    public static Quote quote(BigDecimal principal,BigDecimal contractedRate,
            BigDecimal applicableRate,BigDecimal penaltyPoints,
            LocalDate opened,LocalDate maturity,LocalDate closure){
        FixedDepositPolicy.validate(principal,opened,maturity);
        if(closure==null || closure.isBefore(opened) || !closure.isBefore(maturity))
            throw new IllegalArgumentException("Invalid premature closure date");
        validateRate(contractedRate);
        validateRate(applicableRate);
        validateRate(penaltyPoints);
        BigDecimal base=principal.setScale(2,RoundingMode.UNNECESSARY);
        if(closure.isBefore(opened.plusDays(7)))
            return new Quote(BigDecimal.ZERO.setScale(4),BigDecimal.ZERO.setScale(2),base);
        BigDecimal rate=contractedRate.min(applicableRate).subtract(penaltyPoints)
            .max(BigDecimal.ZERO).setScale(4,RoundingMode.UNNECESSARY);
        BigDecimal payout=FixedDepositMaturityCalculator.payout(base,rate,opened,closure);
        return new Quote(rate,payout.subtract(base),payout);
    }
    private static void validateRate(BigDecimal rate){
        if(rate==null || rate.signum()<0 || rate.compareTo(BigDecimal.valueOf(100))>0 ||
                rate.stripTrailingZeros().scale()>4)
            throw new IllegalArgumentException("Invalid rate or penalty");
    }
}
