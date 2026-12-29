package com.bank.report;
import java.time.Instant;
import java.util.Objects;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

@Service
public class ReconciliationReviewService {
    public enum Status {OPEN,INVESTIGATING,RESOLVED,DISMISSED}
    public enum Reason {RECHECK_MATCHED,CORRECTION_VERIFIED,TRANSIENT_OBSERVATION}
    public record Review(long findingId,Status status,Reason reason,Instant reviewedAt){}
    private final JdbcTemplate jdbc;
    public ReconciliationReviewService(JdbcTemplate jdbc){this.jdbc=jdbc;}
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public Review review(long admin,long id,Status expected,Status next,Reason reason){
        if(admin<=0 || jdbc.query("SELECT id FROM bank_users WHERE id=? AND role='ADMIN' AND enabled=true",(rs,n)->rs.getLong(1),admin).isEmpty())
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        if(id<=0 || expected==null || next==null || next==Status.OPEN ||
            (next==Status.INVESTIGATING && reason!=null) ||
            (next==Status.RESOLVED && reason!=Reason.RECHECK_MATCHED && reason!=Reason.CORRECTION_VERIFIED) ||
            (next==Status.DISMISSED && reason!=Reason.TRANSIENT_OBSERVATION))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        // Serialize all review transitions for this original finding; do not update the observation.
        if(jdbc.query("SELECT id FROM reconciliation_findings WHERE id=? FOR UPDATE",(rs,n)->rs.getLong(1),id).isEmpty())
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        var rows=jdbc.query("SELECT status,reason,reviewed_at FROM reconciliation_finding_reviews WHERE finding_id=?",(rs,n)->
            new Review(id,Status.valueOf(rs.getString(1)),rs.getString(2)==null?null:Reason.valueOf(rs.getString(2)),rs.getTimestamp(3).toInstant()),id);
        Review current=rows.isEmpty()?new Review(id,Status.OPEN,null,null):rows.getFirst();
        if(current.status()==next && Objects.equals(current.reason(),reason))return current;
        if(current.status()!=expected ||
            !(current.status()==Status.OPEN && next==Status.INVESTIGATING ||
              current.status()==Status.INVESTIGATING && (next==Status.RESOLVED || next==Status.DISMISSED)))
            throw new ResponseStatusException(HttpStatus.CONFLICT);
        if(rows.isEmpty())jdbc.update("INSERT INTO reconciliation_finding_reviews(finding_id,status,reason,reviewed_by) VALUES (?,?,?,?)",
            id,next.name(),reason==null?null:reason.name(),admin);
        else jdbc.update("UPDATE reconciliation_finding_reviews SET status=?,reason=?,reviewed_by=?,reviewed_at=CURRENT_TIMESTAMP(6) WHERE finding_id=?",
            next.name(),reason==null?null:reason.name(),admin,id);
        jdbc.update("INSERT INTO audit_events(actor_user_id,action_code,resource_type,resource_id) VALUES (?,?,'RECONCILIATION_FINDING',?)",admin,"RECONCILIATION_"+next.name(),id);
        return jdbc.queryForObject("SELECT reviewed_at FROM reconciliation_finding_reviews WHERE finding_id=?",
            (rs,n)->new Review(id,next,reason,rs.getTimestamp(1).toInstant()),id);
    }
}
