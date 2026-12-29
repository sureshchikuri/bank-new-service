package com.bank.fraud;
import java.math.BigDecimal;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

@Service
public class FraudReviewService {
    private final JdbcTemplate jdbc;
    public FraudReviewService(JdbcTemplate jdbc){this.jdbc=jdbc;}
    public enum ReviewStatus {OPEN,DISMISSED,ESCALATED}
    public enum Outcome {DISMISSED,ESCALATED}
    public record Alert(long id,long transactionId,long accountId,String rule,BigDecimal amount,String status){}
    private void admin(long actor){
        if(actor<=0 || jdbc.query("SELECT id FROM bank_users WHERE id=? AND role='ADMIN' AND enabled=true",(rs,n)->rs.getLong(1),actor).isEmpty())
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
    }
    @Transactional(readOnly=true)
    public List<Alert> list(long actor,long afterId,int limit){
        return list(actor,afterId,limit,null);
    }
    @Transactional(readOnly=true)
    public List<Alert> list(long actor,long afterId,int limit,ReviewStatus status){
        admin(actor);
        if(afterId<0 || limit<1 || limit>100)throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        String sql="SELECT id,transaction_id,account_id,rule_code,observed_amount,review_status FROM fraud_alerts WHERE id>?";
        Object[] args=status==null?new Object[]{afterId,limit}:new Object[]{afterId,status.name(),limit};
        if(status!=null)sql+=" AND review_status=?";
        return jdbc.query(sql+" ORDER BY id LIMIT ?",
            (rs,n)->new Alert(rs.getLong(1),rs.getLong(2),rs.getLong(3),rs.getString(4),rs.getBigDecimal(5),rs.getString(6)),args);
    }
    @Transactional
    public void review(long actor,long id,Outcome outcome){
        admin(actor);
        if(id<=0 || outcome==null)throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        var rows=jdbc.query("SELECT review_status FROM fraud_alerts WHERE id=? FOR UPDATE",(rs,n)->rs.getString(1),id);
        if(rows.isEmpty())throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        if(rows.getFirst().equals(outcome.name()))return;
        if(!rows.getFirst().equals("OPEN"))throw new ResponseStatusException(HttpStatus.CONFLICT);
        jdbc.update("UPDATE fraud_alerts SET review_status=?,reviewed_by=?,reviewed_at=CURRENT_TIMESTAMP(6) WHERE id=?",outcome.name(),actor,id);
        jdbc.update("INSERT INTO audit_events(actor_user_id,action_code,resource_type,resource_id) VALUES (?,?,'FRAUD_ALERT',?)",actor,"FRAUD_"+outcome.name(),id);
    }
}
