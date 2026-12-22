package com.bank.loan;

import java.math.BigDecimal;
import java.time.LocalDate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

@Service
public class IdempotentLoanApplicationService {
    private final JdbcTemplate jdbc;
    private final LoanApplicationService applications;
    public IdempotentLoanApplicationService(JdbcTemplate jdbc,LoanApplicationService applications){
        this.jdbc=jdbc;this.applications=applications;
    }
    private record Existing(long id,long accountId,String type,BigDecimal principal,int months){}
    @Transactional
    public long apply(long userId,long accountId,Loan.Type type,BigDecimal principal,int months,String key,LocalDate date){
        if(userId<=0 || accountId<=0 || type==null || principal==null || principal.signum()<=0 ||
            principal.stripTrailingZeros().scale()>2 || months<1 || months>600 || date==null ||
            key==null || !key.matches("[A-Za-z0-9._:-]{1,128}"))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        if(jdbc.query("SELECT id FROM bank_users WHERE id=? AND role='CUSTOMER' FOR UPDATE",
            (rs,n)->rs.getLong(1),userId).isEmpty())
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        var existing=jdbc.query("""
            SELECT l.id,l.account_id,l.loan_type,l.principal,l.tenure_months
            FROM loan_application_requests r JOIN loans l ON l.id=r.loan_id
            WHERE r.user_id=? AND r.request_key=? FOR UPDATE
            """,(rs,n)->new Existing(rs.getLong(1),rs.getLong(2),rs.getString(3),rs.getBigDecimal(4),rs.getInt(5)),
            userId,key.getBytes(java.nio.charset.StandardCharsets.US_ASCII));
        if(!existing.isEmpty()){
            var e=existing.getFirst();
            if(e.accountId()!=accountId || !e.type().equals(type.name()) ||
                e.principal().compareTo(principal)!=0 || e.months()!=months)
                throw new ResponseStatusException(HttpStatus.CONFLICT,"Idempotency key already used");
            return e.id();
        }
        long id=applications.apply(userId,accountId,type,principal,months,date);
        if(jdbc.update("INSERT INTO loan_application_requests(user_id,request_key,loan_id) VALUES (?,?,?)",
            userId,key.getBytes(java.nio.charset.StandardCharsets.US_ASCII),id)!=1)
            throw new IllegalStateException("Loan request recording failed");
        return id;
    }
}
