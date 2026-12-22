package com.bank.card;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

@Service
public class CreditCardPurchaseService {
    private final JdbcTemplate jdbc;
    private final CardPinService pins;
    public CreditCardPurchaseService(JdbcTemplate jdbc,CardPinService pins){this.jdbc=jdbc;this.pins=pins;}
    public enum Status {PAID,INCORRECT_PIN,BLOCKED}
    public record Receipt(Status status,Long purchaseId,BigDecimal amount,LocalDate date){}
    private record CardRow(String type,BigDecimal daily,BigDecimal credit,BigDecimal outstanding){}
    // Simulated credit purchase: no deposit account debit or external merchant settlement.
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
            SELECT b.card_type,b.daily_limit,b.credit_limit,b.outstanding FROM bank_cards b
            JOIN bank_accounts a ON a.id=b.account_id JOIN customers c ON c.id=a.customer_id
            WHERE b.id=? AND c.user_id=? FOR UPDATE
            """,(rs,n)->new CardRow(rs.getString(1),rs.getBigDecimal(2),rs.getBigDecimal(3),rs.getBigDecimal(4)),card,user);
        if(rows.isEmpty())throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        var row=rows.getFirst();
        if(!"CREDIT".equals(row.type()))throw new ResponseStatusException(HttpStatus.CONFLICT);
        byte[] bytes=key.getBytes(StandardCharsets.US_ASCII);
        var prior=jdbc.query("SELECT id,amount,business_date FROM credit_card_purchases WHERE card_id=? AND request_key=? FOR UPDATE",
            (rs,n)->new Receipt(Status.PAID,rs.getLong(1),rs.getBigDecimal(2),rs.getDate(3).toLocalDate()),card,bytes);
        if(!prior.isEmpty()){
            if(prior.getFirst().amount().compareTo(amount)!=0)throw new ResponseStatusException(HttpStatus.CONFLICT);
            return prior.getFirst();
        }
        var result=pins.verify(user,card,pin);
        if(result!=CardPinService.Result.VERIFIED)
            return new Receipt(result==CardPinService.Result.BLOCKED?Status.BLOCKED:Status.INCORRECT_PIN,null,null,null);
        BigDecimal used=jdbc.queryForObject("SELECT COALESCE(SUM(amount),0) FROM credit_card_purchases WHERE card_id=? AND business_date=?",BigDecimal.class,card,date);
        if(used.add(amount).compareTo(row.daily())>0)
            throw new ResponseStatusException(HttpStatus.CONFLICT,"Daily card limit exceeded");
        if(row.outstanding().add(amount).compareTo(row.credit())>0)
            throw new ResponseStatusException(HttpStatus.CONFLICT,"Available credit exceeded");
        jdbc.update("UPDATE bank_cards SET outstanding=outstanding+?,version=version+1 WHERE id=?",amount,card);
        jdbc.update("INSERT INTO credit_card_purchases(card_id,request_key,amount,business_date) VALUES (?,?,?,?)",card,bytes,amount,date);
        long id=jdbc.queryForObject("SELECT id FROM credit_card_purchases WHERE card_id=? AND request_key=?",Long.class,card,bytes);
        jdbc.update("INSERT INTO credit_card_accounting(purchase_id,amount) VALUES (?,?)",id,amount);
        return new Receipt(Status.PAID,id,amount,date);
    }
}
