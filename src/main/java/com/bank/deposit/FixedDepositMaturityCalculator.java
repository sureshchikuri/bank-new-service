package com.bank.deposit;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;

/** Quarterly anniversary compounding with actual days in the final partial quarter.
 * Round only the final payout to paise. This convention requires bank policy approval.
 */
public final class FixedDepositMaturityCalculator {
    private static final MathContext MC=MathContext.DECIMAL128;
    private FixedDepositMaturityCalculator(){}
    public static BigDecimal payout(BigDecimal principal,BigDecimal annualRate,
            LocalDate openedOn,LocalDate maturesOn){
        FixedDepositPolicy.validate(principal,openedOn,maturesOn);
        if(annualRate==null || annualRate.signum()<0 ||
                annualRate.compareTo(BigDecimal.valueOf(100))>0 ||
                annualRate.stripTrailingZeros().scale()>4)
            throw new IllegalArgumentException("Invalid annual rate");
        BigDecimal quarterly=annualRate.divide(BigDecimal.valueOf(400),MC);
        BigDecimal factor=BigDecimal.ONE.add(quarterly,MC);
        int quarters=0;
        while(!openedOn.plusMonths(3L*(quarters+1)).isAfter(maturesOn))quarters++;
        LocalDate last=openedOn.plusMonths(3L*quarters);
        LocalDate next=openedOn.plusMonths(3L*(quarters+1));
        BigDecimal fraction=BigDecimal.valueOf(ChronoUnit.DAYS.between(last,maturesOn))
            .divide(BigDecimal.valueOf(ChronoUnit.DAYS.between(last,next)),MC);
        return principal.multiply(factor.pow(quarters,MC),MC)
            .multiply(BigDecimal.ONE.add(quarterly.multiply(fraction,MC),MC),MC)
            .setScale(2,RoundingMode.HALF_UP);
    }
}
