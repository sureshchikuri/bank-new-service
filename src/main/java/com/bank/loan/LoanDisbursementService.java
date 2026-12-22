package com.bank.loan;

import com.bank.ledger.LedgerService;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

@Service
public class LoanDisbursementService {
    private final JdbcTemplate jdbc;
    private final LedgerService ledger;
    public LoanDisbursementService(JdbcTemplate jdbc,LedgerService ledger){this.jdbc=jdbc;this.ledger=ledger;}
    public record Receipt(long loanId,long transactionId,BigDecimal amount,LocalDate disbursedOn){}
    private record LoanRow(long accountId,String status,BigDecimal principal,BigDecimal rate,int months,
        String accountStatus,Long transactionId,LocalDate disbursedOn){}
    @Transactional
    public Receipt disburse(long adminId,long loanId,LocalDate date){
        if(adminId<=0 || loanId<=0 || date==null)throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        if(jdbc.query("SELECT id FROM bank_users WHERE id=? AND role='ADMIN' FOR UPDATE",(rs,n)->rs.getLong(1),adminId).isEmpty())
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        var owners=jdbc.query("""
            SELECT c.user_id FROM loans l JOIN bank_accounts a ON a.id=l.account_id
            JOIN customers c ON c.id=a.customer_id WHERE l.id=?
            """,(rs,n)->rs.getLong(1),loanId);
        if(owners.isEmpty())throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        long owner=owners.getFirst();
        if(jdbc.query("SELECT id FROM bank_users WHERE id=? AND role='CUSTOMER' FOR UPDATE",(rs,n)->rs.getLong(1),owner).isEmpty())
            throw new ResponseStatusException(HttpStatus.CONFLICT);
        var rows=jdbc.query("""
            SELECT l.account_id,l.status,l.principal,l.annual_rate,l.tenure_months,a.status,
            l.disbursement_transaction_id,l.disbursed_on
            FROM loans l JOIN bank_accounts a ON a.id=l.account_id WHERE l.id=? FOR UPDATE
            """,(rs,n)->new LoanRow(rs.getLong(1),rs.getString(2),rs.getBigDecimal(3),rs.getBigDecimal(4),
                rs.getInt(5),rs.getString(6),rs.getObject(7,Long.class),rs.getObject(8,LocalDate.class)),loanId);
        if(rows.isEmpty())throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        var loan=rows.getFirst();
        if(loan.transactionId()!=null)return new Receipt(loanId,loan.transactionId(),loan.principal(),loan.disbursedOn());
        if(!"APPROVED".equals(loan.status()) || !"ACTIVE".equals(loan.accountStatus()))
            throw new ResponseStatusException(HttpStatus.CONFLICT,"Loan or account not eligible for disbursement");
        var schedule=LoanScheduleCalculator.schedule(loan.principal(),loan.rate(),loan.months(),date);
        var posting=ledger.disburseLoan(owner,loan.accountId(),loan.principal(),UUID.randomUUID().toString());
        for(var row:schedule){
            if(jdbc.update("""
                INSERT INTO loan_installments(loan_id,installment_number,due_date,principal,interest,amount,remaining_principal)
                VALUES (?,?,?,?,?,?,?)
                """,loanId,row.number(),row.dueDate(),row.principal(),row.interest(),row.amount(),row.remaining())!=1)
                throw new IllegalStateException("Installment persistence failed");
        }
        if(jdbc.update("""
            UPDATE loans SET status='ACTIVE',disbursed_on=?,disbursed_by=?,disbursement_transaction_id=?,version=version+1
            WHERE id=? AND status='APPROVED'
            """,date,adminId,posting.transactionId(),loanId)!=1)
            throw new IllegalStateException("Loan activation failed");
        return new Receipt(loanId,posting.transactionId(),loan.principal(),date);
    }
}
