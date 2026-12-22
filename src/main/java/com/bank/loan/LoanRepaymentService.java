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
public class LoanRepaymentService {
    private final JdbcTemplate jdbc;
    private final LedgerService ledger;
    public LoanRepaymentService(JdbcTemplate jdbc,LedgerService ledger){this.jdbc=jdbc;this.ledger=ledger;}
    public record Receipt(long loanId,int installmentNumber,long transactionId,BigDecimal amount,LocalDate paidOn){}
    private record LoanRow(long accountId,String status,LocalDate disbursedOn){}
    private record Installment(String status,BigDecimal amount,Long transactionId,LocalDate paidOn){}
    @Transactional
    public Receipt repay(long userId,long loanId,int number,LocalDate date){
        if(userId<=0 || loanId<=0 || number<1 || number>600 || date==null)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        if(jdbc.query("SELECT id FROM bank_users WHERE id=? AND role='CUSTOMER' FOR UPDATE",(rs,n)->rs.getLong(1),userId).isEmpty())
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        var loans=jdbc.query("""
            SELECT l.account_id,l.status,l.disbursed_on FROM loans l JOIN bank_accounts a ON a.id=l.account_id
            JOIN customers c ON c.id=a.customer_id WHERE l.id=? AND c.user_id=? FOR UPDATE
            """,(rs,n)->new LoanRow(rs.getLong(1),rs.getString(2),rs.getObject(3,LocalDate.class)),loanId,userId);
        if(loans.isEmpty())throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        var loan=loans.getFirst();
        var rows=jdbc.query("""
            SELECT status,amount,payment_transaction_id,paid_on FROM loan_installments
            WHERE loan_id=? AND installment_number=? FOR UPDATE
            """,(rs,n)->new Installment(rs.getString(1),rs.getBigDecimal(2),rs.getObject(3,Long.class),rs.getObject(4,LocalDate.class)),loanId,number);
        if(rows.isEmpty())throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        var installment=rows.getFirst();
        if("PAID".equals(installment.status()))
            return new Receipt(loanId,number,installment.transactionId(),installment.amount(),installment.paidOn());
        if(!"ACTIVE".equals(loan.status()) || date.isBefore(loan.disbursedOn()))
            throw new ResponseStatusException(HttpStatus.CONFLICT);
        if(jdbc.queryForObject("SELECT COUNT(*) FROM loan_installments WHERE loan_id=? AND installment_number<? AND status<>'PAID'",Long.class,loanId,number)>0)
            throw new ResponseStatusException(HttpStatus.CONFLICT,"Pay earlier installments first");
        var posting=ledger.repayLoan(userId,loan.accountId(),installment.amount(),UUID.randomUUID().toString());
        if(jdbc.update("""
            UPDATE loan_installments SET status='PAID',paid_on=?,payment_transaction_id=?
            WHERE loan_id=? AND installment_number=? AND status IN ('PENDING','OVERDUE')
            """,date,posting.transactionId(),loanId,number)!=1)
            throw new IllegalStateException("Installment update failed");
        if(jdbc.queryForObject("SELECT COUNT(*) FROM loan_installments WHERE loan_id=? AND status<>'PAID'",Long.class,loanId)==0){
            if(jdbc.update("UPDATE loans SET status='CLOSED',closed_on=?,version=version+1 WHERE id=? AND status='ACTIVE'",date,loanId)!=1)
                throw new IllegalStateException("Loan closure failed");
        }
        return new Receipt(loanId,number,posting.transactionId(),installment.amount(),date);
    }
}
