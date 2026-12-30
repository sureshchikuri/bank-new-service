package com.bank.report;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

@Service
public class OperationalAlertQueue {
    private final JdbcTemplate jdbc;
    public OperationalAlertQueue(JdbcTemplate jdbc){this.jdbc=jdbc;}
    public record Claim(long id,String token,int attempts) {
        @Override public String toString() { return "Claim[REDACTED]"; }
    }
    public record Alert(long id,long runId,String status,int attempts,Instant createdAt,Instant availableAt,Instant sentAt){}
    @Transactional
    public Optional<Claim> claim(){
        jdbc.update("UPDATE reconciliation_alerts SET status='FAILED',claim_token=NULL,lease_until=NULL WHERE status='PENDING' AND attempts>=5 AND (lease_until IS NULL OR lease_until<=CURRENT_TIMESTAMP(6)) ORDER BY id LIMIT 100");
        var rows=jdbc.query("""
            SELECT id,attempts FROM reconciliation_alerts WHERE status='PENDING' AND attempts<5
            AND available_at<=CURRENT_TIMESTAMP(6) AND (lease_until IS NULL OR lease_until<=CURRENT_TIMESTAMP(6))
            ORDER BY id LIMIT 1 FOR UPDATE SKIP LOCKED
            """,(rs,n)->new Claim(rs.getLong(1),UUID.randomUUID().toString(),rs.getInt(2)+1));
        if(rows.isEmpty())return Optional.empty();
        var c=rows.getFirst();
        jdbc.update("UPDATE reconciliation_alerts SET claim_token=?,lease_until=DATE_ADD(CURRENT_TIMESTAMP(6),INTERVAL 5 MINUTE),attempts=attempts+1 WHERE id=?",c.token(),c.id());
        return Optional.of(c);
    }
    @Transactional
    public boolean sent(Claim c){
        return jdbc.update("UPDATE reconciliation_alerts SET status='SENT',sent_at=CURRENT_TIMESTAMP(6),claim_token=NULL,lease_until=NULL WHERE id=? AND status='PENDING' AND claim_token=?",c.id(),c.token())==1;
    }
    @Transactional
    public boolean failed(Claim c){
        return jdbc.update("""
            UPDATE reconciliation_alerts SET status=CASE WHEN attempts>=5 THEN 'FAILED' ELSE 'PENDING' END,
            available_at=DATE_ADD(CURRENT_TIMESTAMP(6),INTERVAL 5 MINUTE),claim_token=NULL,lease_until=NULL
            WHERE id=? AND status='PENDING' AND claim_token=?
            """,c.id(),c.token())==1;
    }
    @Transactional(readOnly=true)
    public List<Alert> list(long admin,long afterId,int limit){
        if(admin<=0 || jdbc.query("SELECT id FROM bank_users WHERE id=? AND role='ADMIN' AND enabled=true",(rs,n)->rs.getLong(1),admin).isEmpty())
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        if(afterId<0 || limit<1 || limit>100)throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        return jdbc.query("SELECT id,run_id,status,attempts,created_at,available_at,sent_at FROM reconciliation_alerts WHERE id>? ORDER BY id LIMIT ?",
            (rs,n)->new Alert(rs.getLong(1),rs.getLong(2),rs.getString(3),rs.getInt(4),rs.getTimestamp(5).toInstant(),rs.getTimestamp(6).toInstant(),rs.getTimestamp(7)==null?null:rs.getTimestamp(7).toInstant()),
            afterId,limit);
    }
}
