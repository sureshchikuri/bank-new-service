package com.bank.card;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

@Service
public class CardQueryService {
    private final JdbcTemplate jdbc;
    public CardQueryService(JdbcTemplate jdbc){this.jdbc=jdbc;}
    public record Details(long id,long accountId,String type,String status,String lastFour,BigDecimal dailyLimit,BigDecimal creditLimit,BigDecimal outstanding,BigDecimal availableCredit){}
    public record Entry(String type,long id,BigDecimal amount,LocalDate date,Long transactionId){}
    @Transactional(readOnly=true)
    public Details details(long user,long card){
        if(user<=0 || card<=0)throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        var rows=jdbc.query("""
            SELECT b.id,b.account_id,b.card_type,b.status,b.last_four,b.daily_limit,b.credit_limit,b.outstanding
            FROM bank_cards b JOIN bank_accounts a ON a.id=b.account_id
            JOIN customers c ON c.id=a.customer_id JOIN bank_users u ON u.id=c.user_id
            WHERE b.id=? AND u.id=? AND u.role='CUSTOMER'
            """,(rs,n)->new Details(rs.getLong(1),rs.getLong(2),rs.getString(3),rs.getString(4),rs.getString(5),
                rs.getBigDecimal(6),rs.getBigDecimal(7),rs.getBigDecimal(8),rs.getBigDecimal(7).subtract(rs.getBigDecimal(8))),card,user);
        if(rows.isEmpty())throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        return rows.getFirst();
    }
    @Transactional(readOnly=true)
    public List<Entry> history(long user,long card,LocalDate from,LocalDate to,int page,int size){
        if(from==null || to==null || from.isAfter(to) || page<0 || size<1 || size>100)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        details(user,card);
        return jdbc.query("""
            SELECT kind,id,amount,business_date,transaction_id FROM (
                SELECT 'DEBIT_PURCHASE' AS kind,id,amount,business_date,transaction_id FROM debit_card_purchases WHERE card_id=? AND business_date BETWEEN ? AND ?
                UNION ALL
                SELECT 'CREDIT_PURCHASE',id,amount,business_date,NULL FROM credit_card_purchases WHERE card_id=? AND business_date BETWEEN ? AND ?
                UNION ALL
                SELECT 'CREDIT_REPAYMENT',id,amount,business_date,transaction_id FROM credit_card_repayments WHERE card_id=? AND business_date BETWEEN ? AND ?
            ) entries ORDER BY business_date DESC,kind,id DESC LIMIT ? OFFSET ?
            """,(rs,n)->new Entry(rs.getString(1),rs.getLong(2),rs.getBigDecimal(3),rs.getDate(4).toLocalDate(),rs.getObject(5,Long.class)),
            card,from,to,card,from,to,card,from,to,size,(long)page*size);
    }
}
