package com.bank.loan;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

@Service
@Transactional(readOnly=true)
public class LoanQueryService {
    private final JdbcTemplate jdbc;
    public LoanQueryService(JdbcTemplate jdbc){this.jdbc=jdbc;}
    public record Summary(long id,long accountId,String type,String status,BigDecimal principal,
        BigDecimal annualRate,int tenureMonths,BigDecimal outstandingPrincipal,LocalDate disbursedOn,LocalDate closedOn){}
    public record Installment(int number,LocalDate dueDate,BigDecimal principal,BigDecimal interest,
        BigDecimal amount,String status,LocalDate paidOn,Long transactionId){}
    public Summary details(long user,long id){
        var rows=jdbc.query(OWNED + " AND l.id=?", MAPPER, user, id);
        if(rows.isEmpty())throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        return rows.getFirst();
    }
    public List<Installment> installments(long user,long id){
        details(user,id);
        return jdbc.query("""
            SELECT installment_number,due_date,principal,interest,amount,status,paid_on,payment_transaction_id
            FROM loan_installments WHERE loan_id=? ORDER BY installment_number
            """,(rs,n)->new Installment(rs.getInt(1),rs.getObject(2,LocalDate.class),rs.getBigDecimal(3),rs.getBigDecimal(4),
                rs.getBigDecimal(5),rs.getString(6),rs.getObject(7,LocalDate.class),rs.getObject(8,Long.class)),id);
    }

    private static final String OWNED = """
            SELECT l.id,l.account_id,l.loan_type,l.status,l.principal,l.annual_rate,l.tenure_months,
            CASE WHEN l.status IN ('ACTIVE','CLOSED') THEN
                COALESCE((SELECT SUM(i.principal) FROM loan_installments i WHERE i.loan_id=l.id AND i.status<>'PAID'),0)
                ELSE 0 END,l.disbursed_on,l.closed_on
            FROM loans l JOIN bank_accounts a ON a.id=l.account_id JOIN customers c ON c.id=a.customer_id
            JOIN bank_users u ON u.id=c.user_id WHERE u.id=? AND u.role='CUSTOMER'
            """;
    private static final org.springframework.jdbc.core.RowMapper<Summary> MAPPER = (rs,n)->new Summary(rs.getLong(1),rs.getLong(2),rs.getString(3),rs.getString(4),rs.getBigDecimal(5),
                rs.getBigDecimal(6),rs.getInt(7),rs.getBigDecimal(8),rs.getObject(9,LocalDate.class),rs.getObject(10,LocalDate.class));

    @Transactional(readOnly=true)
    public List<Summary> list(long user, long afterId, int limit) {
        if (user <= 0 || afterId < 0 || limit < 1 || limit > 100)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        return jdbc.query(OWNED + " AND l.id>? ORDER BY l.id LIMIT ?", MAPPER, user, afterId, limit);
    }
}
