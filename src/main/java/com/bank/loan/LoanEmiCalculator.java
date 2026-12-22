package com.bank.loan;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;

public final class LoanEmiCalculator {
    private static final MathContext MC=MathContext.DECIMAL128;
    private LoanEmiCalculator(){}
    /** Nominal annual percentage rate, monthly reducing balance; final installment
     * must be adjusted by the repayment schedule to clear rounding residuals. */
    public static BigDecimal monthly(BigDecimal principal,BigDecimal annualRate,int months){
        if(principal==null || principal.signum()<=0 || principal.stripTrailingZeros().scale()>2 ||
            principal.setScale(2).precision()>19 || annualRate==null || annualRate.signum()<0 ||
            annualRate.compareTo(BigDecimal.valueOf(100))>0 || annualRate.stripTrailingZeros().scale()>4 ||
            months<1 || months>600)throw new IllegalArgumentException("Invalid EMI terms");
        if(annualRate.signum()==0)return principal.divide(BigDecimal.valueOf(months),2,RoundingMode.HALF_UP);
        BigDecimal rate=annualRate.divide(BigDecimal.valueOf(1200),MC);
        BigDecimal factor=BigDecimal.ONE.add(rate,MC).pow(months,MC);
        return principal.multiply(rate,MC).multiply(factor,MC)
            .divide(factor.subtract(BigDecimal.ONE,MC),MC).setScale(2,RoundingMode.HALF_UP);
    }
}
