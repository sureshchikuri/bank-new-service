package com.bank.card;
import com.bank.ledger.LedgerService;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

@Service
public class CreditCardRepaymentService {
    private final JdbcTemplate jdbc;
    private final LedgerService ledger;
    public CreditCardRepaymentService(JdbcTemplate jdbc,LedgerService ledger){this.jdbc=jdbc;this.ledger=ledger;}
    public record Receipt(long transactionId,BigDecimal amount,LocalDate date){}
    private record CardRow(long account,String type,String accountStatus,BigDecimal outstanding){}
    // Repayment is permitted even when the card is blocked; the funding account must be active.
    @Transactional
    public Receipt repay(long user,long card,BigDecimal amount,String key,LocalDate date){
        if(user<=0 || card<=0 || date==null || key==null || !key.matches("[A-Za-z0-9_-]{1,128}") || amount==null || amount.signum()<=0)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        try{amount=amount.setScale(2,RoundingMode.UNNECESSARY);}
        catch(ArithmeticException e){throw new ResponseStatusException(HttpStatus.BAD_REQUEST);}
        if(amount.precision()>19)throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        if(jdbc.query("SELECT id FROM bank_users WHERE id=? AND role='CUSTOMER' FOR UPDATE",(rs,n)->rs.getLong(1),user).isEmpty())
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        var rows=jdbc.query("""
            SELECT b.account_id,b.card_type,a.status,b.outstanding FROM bank_cards b
            JOIN bank_accounts a ON a.id=b.account_id JOIN customers c ON c.id=a.customer_id
            WHERE b.id=? AND c.user_id=? FOR UPDATE
            """,(rs,n)->new CardRow(rs.getLong(1),rs.getString(2),rs.getString(3),rs.getBigDecimal(4)),card,user);
        if(rows.isEmpty())throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        var row=rows.getFirst();
        if(!"CREDIT".equals(row.type()))throw new ResponseStatusException(HttpStatus.CONFLICT);
        byte[] bytes=key.getBytes(StandardCharsets.US_ASCII);
        var prior=jdbc.query("SELECT transaction_id,amount,business_date FROM credit_card_repayments WHERE card_id=? AND request_key=? FOR UPDATE",
            (rs,n)->new Receipt(rs.getLong(1),rs.getBigDecimal(2),rs.getDate(3).toLocalDate()),card,bytes);
        if(!prior.isEmpty()){
            if(prior.getFirst().amount().compareTo(amount)!=0)throw new ResponseStatusException(HttpStatus.CONFLICT);
            return prior.getFirst();
        }
        if(!"ACTIVE".equals(row.accountStatus()) || amount.compareTo(row.outstanding())>0)
            throw new ResponseStatusException(HttpStatus.CONFLICT,"Account inactive or repayment exceeds outstanding");
        var posting=ledger.repayCreditCard(user,row.account(),amount,UUID.randomUUID().toString());
        jdbc.update("UPDATE bank_cards SET outstanding=outstanding-?,version=version+1 WHERE id=?",amount,card);
        jdbc.update("INSERT INTO credit_card_repayments(card_id,request_key,amount,business_date,transaction_id) VALUES (?,?,?,?,?)",card,bytes,amount,date,posting.transactionId());
        jdbc.update("INSERT INTO credit_card_accounting(repayment_id,amount) SELECT id,-amount FROM credit_card_repayments WHERE transaction_id=?",posting.transactionId());
        return new Receipt(posting.transactionId(),amount,date);
    }
}
