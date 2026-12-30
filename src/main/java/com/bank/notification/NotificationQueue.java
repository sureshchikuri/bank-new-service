package com.bank.notification;
import java.util.UUID;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class NotificationQueue {
    private final JdbcTemplate jdbc;
    public NotificationQueue(JdbcTemplate jdbc){this.jdbc=jdbc;}
    public record Claim(long id,String token,String email,int attempts) {
        @Override public String toString() { return "Claim[REDACTED]"; }
    }
    @Transactional(isolation=org.springframework.transaction.annotation.Isolation.READ_COMMITTED)
    public Optional<Claim> claim(){
        jdbc.update("UPDATE notification_outbox SET status='FAILED',claim_token=NULL,lease_until=NULL WHERE status='PENDING' AND attempts>=5 AND (lease_until IS NULL OR lease_until<=CURRENT_TIMESTAMP(6)) ORDER BY attempts,lease_until,id LIMIT 100");
        var rows=jdbc.query("""
            SELECT n.id,u.email,n.attempts FROM notification_outbox n
            LEFT JOIN bank_users u ON u.id=n.recipient_user_id
            WHERE n.status='PENDING' AND n.available_at<=CURRENT_TIMESTAMP(6)
            AND n.attempts<5 AND (n.lease_until IS NULL OR n.lease_until<=CURRENT_TIMESTAMP(6))
            ORDER BY n.available_at,n.id LIMIT 1 FOR UPDATE OF n SKIP LOCKED
            """,(rs,i)->new Claim(rs.getLong(1),UUID.randomUUID().toString(),rs.getString(2),rs.getInt(3)+1));
        if(rows.isEmpty())return Optional.empty();
        var c=rows.getFirst();
        jdbc.update("UPDATE notification_outbox SET claim_token=?,lease_until=DATE_ADD(CURRENT_TIMESTAMP(6),INTERVAL 5 MINUTE),attempts=attempts+1 WHERE id=?",c.token(),c.id());
        return Optional.of(c);
    }
    @Transactional
    public boolean sent(Claim c){
        return jdbc.update("UPDATE notification_outbox SET status='SENT',sent_at=CURRENT_TIMESTAMP(6),claim_token=NULL,lease_until=NULL WHERE id=? AND status='PENDING' AND claim_token=?",c.id(),c.token())==1;
    }
    @Transactional
    public boolean failed(Claim c){
        return jdbc.update("""
            UPDATE notification_outbox SET status=CASE WHEN attempts>=5 THEN 'FAILED' ELSE 'PENDING' END,
            available_at=DATE_ADD(CURRENT_TIMESTAMP(6),INTERVAL 5 MINUTE),claim_token=NULL,lease_until=NULL
            WHERE id=? AND status='PENDING' AND claim_token=?
            """,c.id(),c.token())==1;
    }
}
