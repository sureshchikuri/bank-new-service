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
public class DebitCardPurchaseService {
    private final JdbcTemplate jdbc;
    private final CardPinService pins;
    private final LedgerService ledger;
    public DebitCardPurchaseService(JdbcTemplate jdbc,CardPinService pins,LedgerService ledger){
        this.jdbc=jdbc;this.pins=pins;this.ledger=ledger;
    }
    public enum Status {PAID,INCORRECT_PIN,BLOCKED}
    public record Receipt(Status status,Long transactionId,BigDecimal amount,LocalDate date){}
    private record CardRow(long account,String type,BigDecimal limit){}
    // Internal demo purchase; date must come from the trusted bank clock.
    @Transactional
    public Receipt purchase(long user,long card,BigDecimal amount,String key,String pin,LocalDate date){
        if(user<=0 || card<=0 || date==null || key==null || !key.matches("[A-Za-z0-9_-]{1,128}")
            || pin==null || !pin.matches("[0-9]{4}") || amount==null || amount.signum()<=0)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        try{amount=amount.setScale(2,RoundingMode.UNNECESSARY);}
        catch(ArithmeticException e){throw new ResponseStatusException(HttpStatus.BAD_REQUEST);}
        if(amount.precision()>19)throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        if(jdbc.query("SELECT id FROM bank_users WHERE id=? AND role='CUSTOMER' FOR UPDATE",(rs,n)->rs.getLong(1),user).isEmpty())
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        var rows=jdbc.query("""
            SELECT b.account_id,b.card_type,b.daily_limit FROM bank_cards b
            JOIN bank_accounts a ON a.id=b.account_id JOIN customers c ON c.id=a.customer_id
            WHERE b.id=? AND c.user_id=? FOR UPDATE
            """,(rs,n)->new CardRow(rs.getLong(1),rs.getString(2),rs.getBigDecimal(3)),card,user);
        if(rows.isEmpty())throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        var row=rows.getFirst();
        if(!"DEBIT".equals(row.type()))throw new ResponseStatusException(HttpStatus.CONFLICT);
        byte[] bytes=key.getBytes(StandardCharsets.US_ASCII);
        var prior=jdbc.query("SELECT transaction_id,amount,business_date FROM debit_card_purchases WHERE card_id=? AND request_key=? FOR UPDATE",
            (rs,n)->new Receipt(Status.PAID,rs.getLong(1),rs.getBigDecimal(2),rs.getDate(3).toLocalDate()),card,bytes);
        if(!prior.isEmpty()){
            if(prior.getFirst().amount().compareTo(amount)!=0)throw new ResponseStatusException(HttpStatus.CONFLICT);
            return prior.getFirst();
        }
        var result=pins.verify(user,card,pin);
        // Wrong PIN must return normally so the counter and block commit.
        if(result!=CardPinService.Result.VERIFIED)
            return new Receipt(result==CardPinService.Result.BLOCKED?Status.BLOCKED:Status.INCORRECT_PIN,null,null,null);
        BigDecimal used=jdbc.queryForObject("SELECT COALESCE(SUM(amount),0) FROM debit_card_purchases WHERE card_id=? AND business_date=?",BigDecimal.class,card,date);
        if(used.add(amount).compareTo(row.limit())>0)
            throw new ResponseStatusException(HttpStatus.CONFLICT,"Daily card limit exceeded");
        var posting=ledger.purchaseWithDebitCard(user,row.account(),amount,UUID.randomUUID().toString());
        jdbc.update("INSERT INTO debit_card_purchases(card_id,request_key,amount,business_date,transaction_id) VALUES (?,?,?,?,?)",
            card,bytes,amount,date,posting.transactionId());
        return new Receipt(Status.PAID,posting.transactionId(),amount,date);
    }
}
