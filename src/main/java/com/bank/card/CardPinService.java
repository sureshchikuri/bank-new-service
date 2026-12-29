package com.bank.card;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

@Service
public class CardPinService {
    private final JdbcTemplate jdbc;
    private final BCryptPasswordEncoder encoder=new BCryptPasswordEncoder(12);
    public CardPinService(JdbcTemplate jdbc){this.jdbc=jdbc;}
    public enum Result {VERIFIED,INCORRECT,BLOCKED}
    private record Row(String status,String accountStatus,String kyc,String hash,int attempts){}
    private Row lock(long user,long card){
        if(user<=0 || card<=0)throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        if(jdbc.query("SELECT id FROM bank_users WHERE id=? AND role='CUSTOMER' FOR UPDATE",(rs,n)->rs.getLong(1),user).isEmpty())
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        var rows=jdbc.query("""
            SELECT b.status,a.status,c.kyc_status,b.pin_hash,b.failed_pin_attempts
            FROM bank_cards b JOIN bank_accounts a ON a.id=b.account_id
            JOIN customers c ON c.id=a.customer_id WHERE b.id=? AND c.user_id=? FOR UPDATE
            """,(rs,n)->new Row(rs.getString(1),rs.getString(2),rs.getString(3),rs.getString(4),rs.getInt(5)),card,user);
        if(rows.isEmpty())throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        return rows.getFirst();
    }
    private void audit(long actor,long card,String action){
        jdbc.update("INSERT INTO audit_events(actor_user_id,action_code,resource_type,resource_id) VALUES (?,?,'CARD',?)",actor,action,card);
    }
    private void validate(String pin){
        if(pin==null || !pin.matches("[0-9]{4}"))throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Invalid demo PIN format");
    }
    private void eligible(Row row){
        if(!"ACTIVE".equals(row.accountStatus()) || !"VERIFIED".equals(row.kyc()))
            throw new ResponseStatusException(HttpStatus.CONFLICT,"Account not eligible");
    }
    @Transactional
    public void activate(long user,long card,String pin){
        validate(pin);
        var row=lock(user,card);
        eligible(row);
        if(!"INACTIVE".equals(row.status()) || row.hash()!=null)
            throw new ResponseStatusException(HttpStatus.CONFLICT,"Card not eligible for initial activation");
        jdbc.update("UPDATE bank_cards SET pin_hash=?,status='ACTIVE',failed_pin_attempts=0,version=version+1 WHERE id=?",encoder.encode(pin),card);
        audit(user,card,"CARD_ACTIVATED");
    }
    // Return failures normally so the attempt counter commits; never throw for a wrong PIN.
    @Transactional
    public Result verify(long user,long card,String pin){
        validate(pin);
        var row=lock(user,card);
        eligible(row);
        if("BLOCKED".equals(row.status()))return Result.BLOCKED;
        if(!"ACTIVE".equals(row.status()) || row.hash()==null)
            throw new ResponseStatusException(HttpStatus.CONFLICT,"Card not active");
        if(encoder.matches(pin,row.hash())){
            if(row.attempts()!=0)jdbc.update("UPDATE bank_cards SET failed_pin_attempts=0,version=version+1 WHERE id=?",card);
            return Result.VERIFIED;
        }
        int attempts=Math.min(3,row.attempts()+1);
        jdbc.update("UPDATE bank_cards SET failed_pin_attempts=?,status=?,version=version+1 WHERE id=?",attempts,attempts==3?"BLOCKED":"ACTIVE",card);
        audit(user,card,attempts==3?"CARD_PIN_BLOCKED":"CARD_PIN_FAILED");
        return attempts==3?Result.BLOCKED:Result.INCORRECT;
    }
    @Transactional
    public void block(long user,long card){
        var row=lock(user,card);
        if("BLOCKED".equals(row.status()))return;
        if(!"ACTIVE".equals(row.status()))throw new ResponseStatusException(HttpStatus.CONFLICT);
        jdbc.update("UPDATE bank_cards SET status='BLOCKED',version=version+1 WHERE id=?",card);
        audit(user,card,"CARD_BLOCKED");
    }

    // Administrator authorizes reset; only the owner can choose the replacement PIN.
    @Transactional
    public void authorizeReset(long admin,long owner,long card){
        if(admin<=0)throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        if(jdbc.query("SELECT id FROM bank_users WHERE id=? AND role='ADMIN' FOR UPDATE",(rs,n)->rs.getLong(1),admin).isEmpty())
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        var row=lock(owner,card);
        eligible(row);
        if(!"BLOCKED".equals(row.status()))throw new ResponseStatusException(HttpStatus.CONFLICT);
        jdbc.update("UPDATE bank_cards SET status='INACTIVE',pin_hash=NULL,failed_pin_attempts=0,version=version+1 WHERE id=?",card);
        audit(admin,card,"CARD_RESET_AUTHORIZED");
    }

    @Transactional
    public Result changePin(long user, long card, String current, String replacement) {
        validate(replacement);
        if (replacement.equals(current)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        Result result = verify(user,card,current);
        if (result != Result.VERIFIED) return result;
        jdbc.update("UPDATE bank_cards SET pin_hash=?,version=version+1 WHERE id=?",encoder.encode(replacement),card);
        audit(user,card,"CARD_PIN_CHANGED");
        return result;
    }

    @Transactional
    public Result reduceLimit(long user, long card, String current, java.math.BigDecimal limit) {
        if (limit == null || limit.signum() <= 0 || limit.scale() > 2)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        Result result = verify(user,card,current);
        if (result != Result.VERIFIED) return result;
        if (jdbc.update("""
                UPDATE bank_cards SET daily_limit=?,version=version+1
                WHERE id=? AND daily_limit>?
                """,limit,card,limit) != 1)
            throw new ResponseStatusException(HttpStatus.CONFLICT);
        audit(user,card,"CARD_LIMIT_REDUCED");
        return result;
    }
}
