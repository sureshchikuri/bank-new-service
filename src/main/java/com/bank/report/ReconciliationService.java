package com.bank.report;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.Duration;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

@Service
public class ReconciliationService {
    private static final int BATCH=100;
    private final JdbcTemplate jdbc;
    private final LedgerMonitoringService ledger;
    public ReconciliationService(JdbcTemplate jdbc,LedgerMonitoringService ledger){this.jdbc=jdbc;this.ledger=ledger;}
    public record Run(long id,Instant startedAt,Instant completedAt,String phase,long cursorId,
        long accountCeiling,long transactionCeiling,long accountsChecked,long transactionsChecked,long discrepancies){}
    public record Finding(long id,String kind,long resourceId,Long postingCount,String difference,Instant observedAt,String reviewStatus,String reviewReason,Instant reviewedAt){}
    private static final String COLUMNS="id,started_at,completed_at,phase,cursor_id,account_ceiling,transaction_ceiling,accounts_checked,transactions_checked,discrepancies";
    private static Run row(java.sql.ResultSet rs,int ignored) throws java.sql.SQLException {
        var completed=rs.getTimestamp(3);
        return new Run(rs.getLong(1),rs.getTimestamp(2).toInstant(),completed==null?null:completed.toInstant(),
            rs.getString(4),rs.getLong(5),rs.getLong(6),rs.getLong(7),rs.getLong(8),rs.getLong(9),rs.getLong(10));
    }
    private void authorize(long actor){
        if(actor<=0 || jdbc.query("SELECT id FROM bank_users WHERE id=? AND role='ADMIN' AND enabled=true",(rs,n)->rs.getLong(1),actor).isEmpty())
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
    }
    private Run read(long id){
        var rows=jdbc.query("SELECT "+COLUMNS+" FROM reconciliation_runs WHERE id=?",ReconciliationService::row,id);
        if(rows.isEmpty())throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        return rows.getFirst();
    }
    private long lock(){
        return jdbc.queryForObject("SELECT COALESCE(current_run_id,0) FROM reconciliation_scan_state WHERE id=1 FOR UPDATE",Long.class);
    }
    private Run start(Long actor){
        long accounts=jdbc.queryForObject("SELECT COALESCE(MAX(id),0) FROM bank_accounts",Long.class);
        long transactions=jdbc.queryForObject("SELECT COALESCE(MAX(id),0) FROM transaction_requests",Long.class);
        var keys=new org.springframework.jdbc.support.GeneratedKeyHolder();
        jdbc.update(connection->{
            var ps=connection.prepareStatement("INSERT INTO reconciliation_runs(started_by,account_ceiling,transaction_ceiling) VALUES (?,?,?)",java.sql.Statement.RETURN_GENERATED_KEYS);
            if(actor==null)ps.setNull(1,java.sql.Types.BIGINT);else ps.setLong(1,actor);
            ps.setLong(2,accounts);ps.setLong(3,transactions);return ps;
        },keys);
        long id=java.util.Objects.requireNonNull(keys.getKey()).longValue();
        jdbc.update("UPDATE reconciliation_scan_state SET current_run_id=? WHERE id=1",id);
        return read(id);
    }
    private void finding(long id,String kind,long resource,Long count,String difference){
        jdbc.update("INSERT INTO reconciliation_findings(run_id,kind,resource_id,posting_count,difference) VALUES (?,?,?,?,?)",
            id,kind,resource,count,new BigDecimal(difference));
    }
    private Run batch(Run run){
        long cursor=run.cursorId(), checked=0, problems=0;
        String phase=run.phase();
        if("ACCOUNTS".equals(phase)){
            var rows=ledger.scanAccounts(cursor,run.accountCeiling(),BATCH);
            for(var row:rows){
                cursor=row.id();checked++;
                if("DISCREPANCY".equals(row.status())){finding(run.id(),"ACCOUNT",row.id(),null,row.difference());problems++;}
            }
            boolean done=rows.size()<BATCH || cursor>=run.accountCeiling();
            jdbc.update("UPDATE reconciliation_runs SET cursor_id=?,phase=?,accounts_checked=accounts_checked+?,discrepancies=discrepancies+? WHERE id=?",
                done?0:cursor,done?"TRANSACTIONS":"ACCOUNTS",checked,problems,run.id());
        }else if("TRANSACTIONS".equals(phase)){
            var rows=ledger.scanTransactions(cursor,run.transactionCeiling(),BATCH);
            for(var row:rows){
                cursor=row.id();checked++;
                if("DISCREPANCY".equals(row.status())){finding(run.id(),"TRANSACTION",row.id(),row.postingCount(),row.netAmount());problems++;}
            }
            boolean done=rows.size()<BATCH || cursor>=run.transactionCeiling();
            jdbc.update("UPDATE reconciliation_runs SET cursor_id=?,phase=?,transactions_checked=transactions_checked+?,discrepancies=discrepancies+?,completed_at=CASE WHEN ? THEN CURRENT_TIMESTAMP(6) ELSE NULL END WHERE id=?",
                cursor,done?"COMPLETE":"TRANSACTIONS",checked,problems,done,run.id());
        }
        Run result=read(run.id());
        if(result.completedAt()!=null && result.discrepancies()>0)
            jdbc.update("INSERT INTO reconciliation_alerts(run_id) VALUES (?)",result.id());
        return result;
    }

    // A single short write transaction holds the scan-state lock, not a bank-wide ledger lock.
    // READ_COMMITTED avoids opening an old snapshot before acquiring the shared worker lock.
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public Run advance(long admin,long expectedRunId,boolean startNew){
        authorize(admin);
        long current=lock();
        if(expectedRunId<0)throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        if(expectedRunId!=current)throw new ResponseStatusException(HttpStatus.CONFLICT);
        Run run=current==0?null:read(current);
        if(startNew){
            if(run!=null && run.completedAt()==null)throw new ResponseStatusException(HttpStatus.CONFLICT);
            run=start(admin);
        } else if(run==null)throw new ResponseStatusException(HttpStatus.CONFLICT);
        else if(run.completedAt()!=null)return run;
        Run result=batch(run);
        jdbc.update("INSERT INTO audit_events(actor_user_id,action_code,resource_type,resource_id) VALUES (?,'RECONCILIATION_BATCH','RECONCILIATION',?)",admin,result.id());
        return result;
    }

    @Transactional(isolation=Isolation.READ_COMMITTED)
    public void advanceScheduled(){
        long current=lock();
        Run run=current==0?null:read(current);
        if(run!=null && run.completedAt()!=null && run.completedAt().plus(Duration.ofHours(24)).isAfter(Instant.now()))return;
        if(run==null || run.completedAt()!=null)run=start(null);
        batch(run);
    }
    private void validatePage(long cursor,int limit){
        if(cursor<0 || limit<1 || limit>100)throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
    }
    @Transactional(readOnly=true)
    public List<Run> runs(long admin,long beforeId,int limit){
        authorize(admin);validatePage(beforeId,limit);
        return beforeId==0?jdbc.query("SELECT "+COLUMNS+" FROM reconciliation_runs ORDER BY id DESC LIMIT ?",ReconciliationService::row,limit)
            :jdbc.query("SELECT "+COLUMNS+" FROM reconciliation_runs WHERE id<? ORDER BY id DESC LIMIT ?",ReconciliationService::row,beforeId,limit);
    }
    @Transactional(readOnly=true)
    public List<Finding> findings(long admin,long runId,long afterId,int limit){
        authorize(admin);validatePage(afterId,limit);read(runId);
        return jdbc.query("SELECT f.id,f.kind,f.resource_id,f.posting_count,f.difference,f.observed_at,COALESCE(r.status,'OPEN'),r.reason,r.reviewed_at FROM reconciliation_findings f LEFT JOIN reconciliation_finding_reviews r ON r.finding_id=f.id WHERE f.run_id=? AND f.id>? ORDER BY f.id LIMIT ?",
            (rs,n)->new Finding(rs.getLong(1),rs.getString(2),rs.getLong(3),rs.getObject(4,Long.class),
                rs.getBigDecimal(5).setScale(2).toPlainString(),rs.getTimestamp(6).toInstant(),rs.getString(7),rs.getString(8),rs.getTimestamp(9)==null?null:rs.getTimestamp(9).toInstant()),runId,afterId,limit);
    }
}
