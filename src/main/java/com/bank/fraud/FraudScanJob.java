package com.bank.fraud;
import java.math.BigDecimal;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class FraudScanJob {
    private final JdbcTemplate jdbc;
    private final FraudMonitoringService monitoring;
    public FraudScanJob(JdbcTemplate jdbc,FraudMonitoringService monitoring){this.jdbc=jdbc;this.monitoring=monitoring;}
    @Transactional
    public void runBatch(FraudRules rules){
        long cursor=jdbc.queryForObject("SELECT last_posting_id FROM fraud_scan_state WHERE id=1 FOR UPDATE",Long.class);
        var ids=jdbc.query("SELECT id FROM ledger_entries WHERE id>? AND account_id IS NOT NULL AND amount<0 ORDER BY id LIMIT 500",(rs,n)->rs.getLong(1),cursor);
        if(ids.isEmpty()){
            // Revisit historical postings on the next cycle, including late commits below the cursor.
            jdbc.update("UPDATE fraud_scan_state SET last_posting_id=0 WHERE id=1");
            return;
        }
        monitoring.scan(cursor,ids.size(),rules);
        jdbc.update("UPDATE fraud_scan_state SET last_posting_id=? WHERE id=1",ids.getLast());
    }
}
