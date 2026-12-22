package com.bank.loan;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

public final class LoanScheduleCalculator {
    private LoanScheduleCalculator(){}
    public record Installment(int number,LocalDate dueDate,BigDecimal principal,
        BigDecimal interest,BigDecimal amount,BigDecimal remaining){}
    public static List<Installment> schedule(BigDecimal principal,BigDecimal annualRate,
            int months,LocalDate disbursedOn){
        if(disbursedOn==null)throw new IllegalArgumentException("Missing disbursement date");
        BigDecimal emi=LoanEmiCalculator.monthly(principal,annualRate,months);
        BigDecimal remaining=principal.setScale(2,RoundingMode.UNNECESSARY);
        var result=new ArrayList<Installment>();
        for(int i=1;i<=months;i++){
            BigDecimal interest=remaining.multiply(annualRate)
                .divide(BigDecimal.valueOf(1200),2,RoundingMode.HALF_UP);
            BigDecimal portion=i==months?remaining:emi.subtract(interest);
            if(portion.signum()<=0 || (i<months && portion.compareTo(remaining)>=0))
                throw new IllegalArgumentException("Terms cannot produce positive installments at paise precision");
            remaining=remaining.subtract(portion);
            BigDecimal amount=portion.add(interest);
            if(amount.precision()>19)throw new IllegalArgumentException("Installment exceeds storage range");
            result.add(new Installment(i,disbursedOn.plusMonths(i),portion,interest,amount,remaining));
        }
        return List.copyOf(result);
    }
}
