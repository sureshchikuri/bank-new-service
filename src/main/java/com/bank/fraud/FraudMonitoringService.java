package com.bank.fraud;
import java.math.BigDecimal;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class FraudMonitoringService {
    private final JdbcTemplate jdbc;
    public FraudMonitoringService(JdbcTemplate jdbc){this.jdbc=jdbc;}
    private record Posting(long transaction,long account,BigDecimal amount,java.sql.Timestamp time){}
    // Review-only, bounded historical scan. Repeated scans deduplicate alerts.
    @Transactional
    public int scan(long afterId,int limit,FraudRules rules){
        if(afterId<0 || limit<1 || limit>500 || rules==null)throw new IllegalArgumentException("Invalid scan");
        var rows=jdbc.query("""
            SELECT transaction_id,account_id,-amount,created_at FROM ledger_entries
            WHERE id>? AND account_id IS NOT NULL AND amount<0 ORDER BY id LIMIT ?
            """,(rs,n)->new Posting(rs.getLong(1),rs.getLong(2),rs.getBigDecimal(3),rs.getTimestamp(4)),afterId,limit);
        int inserted=0;
        for(var p:rows){
            long count=jdbc.queryForObject("""
                SELECT COUNT(DISTINCT transaction_id) FROM ledger_entries
                WHERE account_id=? AND amount<0 AND created_at>DATE_SUB(?,INTERVAL 1 HOUR) AND created_at<=?
                """,Long.class,p.account(),p.time(),p.time());
            for(var rule:rules.evaluate(p.amount(),count)){
                inserted+=jdbc.update("""
                    INSERT INTO fraud_alerts(transaction_id,account_id,rule_code,observed_amount)
                    VALUES (?,?,?,?) ON DUPLICATE KEY UPDATE id=id
                    """,p.transaction(),p.account(),rule.name(),p.amount());
            }
        }
        return inserted;
    }
}
