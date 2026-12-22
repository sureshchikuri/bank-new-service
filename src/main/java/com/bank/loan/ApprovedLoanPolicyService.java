package com.bank.loan;

import java.math.BigDecimal;
import java.time.LocalDate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

@Service
public class ApprovedLoanPolicyService {
    private final JdbcTemplate jdbc;
    public ApprovedLoanPolicyService(JdbcTemplate jdbc){this.jdbc=jdbc;}
    public record Quote(long policyId,String version,BigDecimal annualRate){}
    private record Policy(Quote quote,BigDecimal min,BigDecimal max,int minMonths,int maxMonths){}
    public Quote quote(Loan.Type type,BigDecimal principal,int months,LocalDate date){
        if(type==null || principal==null || principal.signum()<=0 ||
            principal.stripTrailingZeros().scale()>2 || months<1 || months>600 || date==null)
            throw new IllegalArgumentException("Invalid loan terms");
        var policies=jdbc.query("""
            SELECT id,policy_version,annual_rate,minimum_principal,maximum_principal,minimum_months,maximum_months
            FROM loan_product_policies WHERE loan_type=? AND approval_status='APPROVED'
            AND effective_from<=? AND effective_until_exclusive>?
            """,(rs,n)->new Policy(new Quote(rs.getLong(1),rs.getString(2),rs.getBigDecimal(3)),
                rs.getBigDecimal(4),rs.getBigDecimal(5),rs.getInt(6),rs.getInt(7)),type.name(),date,date);
        if(policies.size()!=1)throw new IllegalStateException("No unambiguous approved loan policy");
        var p=policies.getFirst();
        if(principal.compareTo(p.min())<0 || principal.compareTo(p.max())>0 ||
            months<p.minMonths() || months>p.maxMonths())
            throw new IllegalArgumentException("Loan outside approved product limits");
        return p.quote();
    }
}
