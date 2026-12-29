package com.bank.report;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

@Service
public class LedgerMonitoringService {
    private final JdbcTemplate jdbc;
    public LedgerMonitoringService(JdbcTemplate jdbc) { this.jdbc=jdbc; }

    public record TransactionCheck(long id, Instant createdAt, long postingCount,
        String debitTotal, String netAmount, String status) {}
    public record AccountCheck(long id, String accountStatus, String recordedBalance,
        String ledgerBalance, String difference, String status) {}

    private void authorize(long admin, long afterId, int limit) {
        if (admin<=0 || jdbc.query("SELECT id FROM bank_users WHERE id=? AND role='ADMIN' AND enabled=true",
            (rs,n)->rs.getLong(1),admin).isEmpty())
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        if (afterId<0 || limit<1 || limit>100)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
    }

    private static String decimal(BigDecimal amount) { return amount.setScale(2).toPlainString(); }
    private static String status(boolean matched) { return matched ? "MATCHED" : "DISCREPANCY"; }

    @Transactional(readOnly=true)
    public List<TransactionCheck> transactions(long admin, long afterId, int limit) {
        authorize(admin,afterId,limit);
        return scanTransactions(afterId,Long.MAX_VALUE,limit);
    }

    List<TransactionCheck> scanTransactions(long afterId,long ceiling,int limit) {
        return jdbc.query("""
            SELECT t.id,t.created_at,COUNT(l.id),COALESCE(SUM(l.amount),0),
              COALESCE(SUM(CASE WHEN l.amount<0 THEN -l.amount ELSE 0 END),0),
              SUM(CASE WHEN l.amount>0 THEN 1 ELSE 0 END),
              SUM(CASE WHEN l.amount<0 THEN 1 ELSE 0 END)
            FROM (SELECT id,created_at FROM transaction_requests WHERE id>? AND id<=? ORDER BY id LIMIT ?) t
            LEFT JOIN ledger_entries l ON l.transaction_id=t.id
            GROUP BY t.id,t.created_at ORDER BY t.id
            """,(rs,n)->{
                long count=rs.getLong(3);
                BigDecimal net=rs.getBigDecimal(4);
                boolean matched=count==2 && net.signum()==0 && rs.getInt(6)==1 && rs.getInt(7)==1;
                return new TransactionCheck(rs.getLong(1),rs.getTimestamp(2).toInstant(),count,
                    decimal(rs.getBigDecimal(5)),decimal(net),status(matched));
            },afterId,ceiling,limit);
    }

    @Transactional(readOnly=true)
    public List<AccountCheck> accounts(long admin, long afterId, int limit) {
        authorize(admin,afterId,limit);
        return scanAccounts(afterId,Long.MAX_VALUE,limit);
    }

    List<AccountCheck> scanAccounts(long afterId,long ceiling,int limit) {
        return jdbc.query("""
            SELECT a.id,a.status,a.balance,
              COALESCE((SELECT SUM(l.amount) FROM ledger_entries l WHERE l.account_id=a.id),0)
            FROM (SELECT id,status,balance FROM bank_accounts WHERE id>? AND id<=? ORDER BY id LIMIT ?) a
            ORDER BY a.id
            """,(rs,n)->{
                BigDecimal balance=rs.getBigDecimal(3), ledger=rs.getBigDecimal(4);
                BigDecimal difference=balance.subtract(ledger);
                return new AccountCheck(rs.getLong(1),rs.getString(2),decimal(balance),
                    decimal(ledger),decimal(difference),status(difference.signum()==0));
            },afterId,ceiling,limit);
    }
}
