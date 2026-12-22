package com.bank.loan;

import java.math.BigDecimal;
import java.time.LocalDate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

@Service
public class LoanApplicationService {
    private final JdbcTemplate jdbc;
    private final LoanRepository loans;
    private final ApprovedLoanPolicyService policies;
    public LoanApplicationService(JdbcTemplate jdbc,LoanRepository loans,ApprovedLoanPolicyService policies){
        this.jdbc=jdbc;this.loans=loans;this.policies=policies;
    }
    // Internal only: caller supplies authenticated customer identity and trusted bank date.
    @Transactional
    public long apply(long userId,long accountId,Loan.Type type,BigDecimal principal,int months,LocalDate date){
        if(userId<=0 || accountId<=0 || date==null)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        if(jdbc.query("SELECT id FROM bank_users WHERE id=? AND role='CUSTOMER' FOR UPDATE",
            (rs,n)->rs.getLong(1),userId).isEmpty())
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        if(jdbc.query("""
            SELECT a.id FROM bank_accounts a JOIN customers c ON c.id=a.customer_id
            WHERE a.id=? AND c.user_id=? AND a.status='ACTIVE' FOR UPDATE
            """,(rs,n)->rs.getLong(1),accountId,userId).isEmpty())
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        Loan loan;
        try {
            loan=new Loan(accountId,type,principal,months);
            var quote=policies.quote(type,principal,months,date);
            LoanScheduleCalculator.schedule(principal,quote.annualRate(),months,date);
        } catch(IllegalArgumentException e){
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Invalid loan terms",e);
        } catch(IllegalStateException e){
            throw new ResponseStatusException(HttpStatus.CONFLICT,"Approved loan policy unavailable",e);
        }
        // Application is not a rate commitment. Approval must revalidate and persist policy provenance.
        return loans.saveAndFlush(loan).getId();
    }
}
