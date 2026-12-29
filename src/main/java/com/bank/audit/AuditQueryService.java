package com.bank.audit;
import java.time.Instant;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

@Service
public class AuditQueryService {
    private final JdbcTemplate jdbc;
    public AuditQueryService(JdbcTemplate jdbc){this.jdbc=jdbc;}
    public record Event(long id,long actorUserId,String action,String resourceType,long resourceId,Instant occurredAt){}
    @Transactional(readOnly=true)
    public List<Event> history(long admin,Long actor,String action,long afterId,int limit){
        if(admin<=0 || afterId<0 || limit<1 || limit>100 || (actor!=null && actor<=0)
            || (action!=null && !action.matches("[A-Z_]{1,40}")))throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        if(jdbc.query("SELECT id FROM bank_users WHERE id=? AND role='ADMIN' AND enabled=true",(rs,n)->rs.getLong(1),admin).isEmpty())
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        // Build only fixed predicate fragments; bind every input. Avoid optional ORs
        // so the actor/action keyset indexes are usable by the optimizer.
        var sql=new StringBuilder("SELECT id,actor_user_id,action_code,resource_type,resource_id,occurred_at FROM audit_events WHERE id>?");
        var args=new java.util.ArrayList<Object>();
        args.add(afterId);
        if(actor!=null){sql.append(" AND actor_user_id=?");args.add(actor);}
        if(action!=null){sql.append(" AND action_code=?");args.add(action);}
        sql.append(" ORDER BY id LIMIT ?");
        args.add(limit);
        return jdbc.query(sql.toString(),(rs,n)->new Event(rs.getLong(1),rs.getLong(2),rs.getString(3),rs.getString(4),rs.getLong(5),rs.getTimestamp(6).toInstant()),args.toArray());
    }
}
