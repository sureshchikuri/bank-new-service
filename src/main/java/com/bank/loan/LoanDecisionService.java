package com.bank.loan;

import java.math.BigDecimal;
import java.time.LocalDate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

@Service
public class LoanDecisionService {
    private final JdbcTemplate jdbc;
    private final ApprovedLoanPolicyService policies;
    public LoanDecisionService(JdbcTemplate jdbc,ApprovedLoanPolicyService policies){
        this.jdbc=jdbc;this.policies=policies;
    }
    public record Decision(long id,String status,Long policyId,BigDecimal annualRate){}
    private record Application(String status,Loan.Type type,BigDecimal principal,int months,
        String accountStatus,Long policyId,BigDecimal rate){}
    @Transactional
    public Decision decide(long adminId,long loanId,boolean approve,LocalDate date){
        if(adminId<=0 || loanId<=0 || date==null)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        if(jdbc.query("SELECT id FROM bank_users WHERE id=? AND role='ADMIN' FOR UPDATE",
            (rs,n)->rs.getLong(1),adminId).isEmpty())
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        var owners=jdbc.query("""
            SELECT c.user_id FROM loans l JOIN bank_accounts a ON a.id=l.account_id
            JOIN customers c ON c.id=a.customer_id WHERE l.id=?
            """,(rs,n)->rs.getLong(1),loanId);
        if(owners.isEmpty())throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        if(jdbc.query("SELECT id FROM bank_users WHERE id=? FOR UPDATE",(rs,n)->rs.getLong(1),owners.getFirst()).isEmpty())
            throw new ResponseStatusException(HttpStatus.CONFLICT);
        var rows=jdbc.query("""
            SELECT l.status,l.loan_type,l.principal,l.tenure_months,a.status,l.policy_id,l.annual_rate
            FROM loans l JOIN bank_accounts a ON a.id=l.account_id WHERE l.id=? FOR UPDATE
            """,(rs,n)->new Application(rs.getString(1),Loan.Type.valueOf(rs.getString(2)),
                rs.getBigDecimal(3),rs.getInt(4),rs.getString(5),rs.getObject(6,Long.class),rs.getBigDecimal(7)),loanId);
        if(rows.isEmpty())throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        var app=rows.getFirst();
        String target=approve?"APPROVED":"REJECTED";
        if(target.equals(app.status()))return new Decision(loanId,target,app.policyId(),app.rate());
        if(!"APPLIED".equals(app.status()))throw new ResponseStatusException(HttpStatus.CONFLICT,"Loan already decided");
        Long policyId=null;
        BigDecimal rate=null;
        if(approve){
            if(!"ACTIVE".equals(app.accountStatus()))throw new ResponseStatusException(HttpStatus.CONFLICT,"Account inactive");
            try {
                var quote=policies.quote(app.type(),app.principal(),app.months(),date);
                LoanScheduleCalculator.schedule(app.principal(),quote.annualRate(),app.months(),date);
                policyId=quote.policyId();rate=quote.annualRate();
            } catch(IllegalArgumentException | IllegalStateException e){
                throw new ResponseStatusException(HttpStatus.CONFLICT,"Approved loan terms unavailable",e);
            }
        }
        if(jdbc.update("""
            UPDATE loans SET status=?,policy_id=?,annual_rate=?,decided_by=?,decided_at=CURRENT_TIMESTAMP,
            version=version+1 WHERE id=? AND status='APPLIED'
            """,target,policyId,rate,adminId,loanId)!=1)
            throw new IllegalStateException("Loan decision failed");
        return new Decision(loanId,target,policyId,rate);
    }
}
