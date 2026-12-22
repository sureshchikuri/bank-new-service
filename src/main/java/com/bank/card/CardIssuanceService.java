package com.bank.card;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

@Service
public class CardIssuanceService {
    private final JdbcTemplate jdbc;
    private final CardRepository cards;
    public CardIssuanceService(JdbcTemplate jdbc,CardRepository cards){this.jdbc=jdbc;this.cards=cards;}
    public record Receipt(long id,long accountId,Card.Type type,String lastFour,BigDecimal dailyLimit,BigDecimal creditLimit){}
    private Receipt receipt(Card c){return new Receipt(c.getId(),c.getAccountId(),c.getType(),c.getLastFour(),c.getDailyLimit(),c.getCreditLimit());}
    // Internal admin-approved demo issuance; limits are explicitly authorized by the administrator.
    @Transactional
    public Receipt issue(long admin,long owner,long account,Card.Type type,BigDecimal daily,BigDecimal credit,String key){
        if(admin<=0 || owner<=0 || account<=0 || key==null || !key.matches("[A-Za-z0-9_-]{1,128}"))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        Card candidate;
        try {candidate=new Card(account,type,daily,credit);}
        catch(IllegalArgumentException e){throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Invalid card terms",e);}
        if(jdbc.query("SELECT id FROM bank_users WHERE id=? AND role='ADMIN' FOR UPDATE",(rs,n)->rs.getLong(1),admin).isEmpty())
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        if(jdbc.query("SELECT id FROM bank_users WHERE id=? AND role='CUSTOMER' FOR UPDATE",(rs,n)->rs.getLong(1),owner).isEmpty())
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        var accounts=jdbc.query("""
            SELECT a.status,c.kyc_status FROM bank_accounts a JOIN customers c ON c.id=a.customer_id
            WHERE a.id=? AND c.user_id=? FOR UPDATE
            """,(rs,n)->new String[]{rs.getString(1),rs.getString(2)},account,owner);
        if(accounts.isEmpty())throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        byte[] bytes=key.getBytes(StandardCharsets.US_ASCII);
        var prior=jdbc.query("SELECT card_id FROM card_issuance_requests WHERE admin_id=? AND request_key=? FOR UPDATE",(rs,n)->rs.getLong(1),admin,bytes);
        if(!prior.isEmpty()){
            var existing=cards.lockById(prior.getFirst()).orElseThrow();
            if(existing.getAccountId()!=account || existing.getType()!=type || existing.getDailyLimit().compareTo(daily)!=0 || existing.getCreditLimit().compareTo(credit)!=0)
                throw new ResponseStatusException(HttpStatus.CONFLICT,"Request key already used");
            return receipt(existing);
        }
        if(!"ACTIVE".equals(accounts.getFirst()[0]) || !"VERIFIED".equals(accounts.getFirst()[1]))
            throw new ResponseStatusException(HttpStatus.CONFLICT,"Active account and verified KYC required");
        if(jdbc.queryForObject("SELECT COUNT(*) FROM bank_cards WHERE account_id=? AND card_type=? AND status<>'CLOSED'",Long.class,account,type.name())>0)
            throw new ResponseStatusException(HttpStatus.CONFLICT,"Existing card of this type");
        var card=cards.saveAndFlush(candidate);
        jdbc.update("INSERT INTO card_issuance_requests(admin_id,request_key,card_id) VALUES (?,?,?)",admin,bytes,card.getId());
        return receipt(card);
    }
}
