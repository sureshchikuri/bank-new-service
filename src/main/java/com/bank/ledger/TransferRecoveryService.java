package com.bank.ledger;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class TransferRecoveryService {
    private final JdbcTemplate jdbc;
    private final LedgerService ledger;
    public TransferRecoveryService(JdbcTemplate jdbc, LedgerService ledger) {
        this.jdbc=jdbc; this.ledger=ledger;
    }
    public record Recovery(String key, long sourceAccountId, String destinationAccountNumber, String amount) {
        @Override public String toString() { return "Recovery[REDACTED]"; }
    }
    private record Stored(Recovery payment,String state) {}
    private static ResponseStatusException error(HttpStatus s) { return new ResponseStatusException(s); }
    private void lockUser(long owner) {
        if(jdbc.queryForList("SELECT id FROM bank_users WHERE id=? FOR UPDATE",Long.class,owner).isEmpty())
            throw error(HttpStatus.FORBIDDEN);
    }
    private void validateKey(String key) {
        if(key==null || !key.matches("[A-Za-z0-9_-]{1,80}")) throw error(HttpStatus.BAD_REQUEST);
    }
    private void requireSource(long owner,long source) {
        if(jdbc.queryForList("""
            SELECT a.id FROM bank_accounts a JOIN customers c ON c.id=a.customer_id
            WHERE a.id=? AND c.user_id=?
            """,Long.class,source,owner).isEmpty()) throw error(HttpStatus.NOT_FOUND);
    }
    private List<Stored> byKey(long owner,String key) {
        return jdbc.query("""
            SELECT idempotency_key,source_account_id,destination_number,amount,state FROM transfer_recovery
            WHERE user_id=? AND idempotency_key=?
            """,(rs,n)->new Stored(new Recovery(rs.getString(1),rs.getLong(2),rs.getString(3),
                rs.getBigDecimal(4)==null?null:rs.getBigDecimal(4).toPlainString()),rs.getString(5)),owner,key);
    }
    private boolean hasPosting(long owner,String key) {
        return !jdbc.queryForList("SELECT id FROM transaction_requests WHERE user_id=? AND idempotency_key=?",
            Long.class,owner,key).isEmpty();
    }
    // Register before sending. Serializing on the same principal row as LedgerService
    // prevents two tabs or sessions from minting different keys for the same open payment.
    @Transactional
    public Recovery prepare(long owner,String key,NumberTransferController.Request request) {
        validateKey(key);
        lockUser(owner);
        requireSource(owner,request.sourceAccountId());
        BigDecimal amount=request.amount().setScale(2,RoundingMode.UNNECESSARY);
        Recovery candidate=new Recovery(key,request.sourceAccountId(),request.destinationAccountNumber(),amount.toPlainString());
        var keyed=byKey(owner,key);
        if(!keyed.isEmpty()) {
            var existing=keyed.getFirst();
            if(!existing.state().equals("OPEN") || !existing.payment().equals(candidate)) throw error(HttpStatus.CONFLICT);
            return existing.payment();
        }
        if(hasPosting(owner,key)) throw error(HttpStatus.CONFLICT);
        var matching=jdbc.query("""
            SELECT idempotency_key FROM transfer_recovery
            WHERE user_id=? AND state='OPEN' AND source_account_id=? AND destination_number=? AND amount=?
            ORDER BY id LIMIT 1
            """,(rs,n)->rs.getString(1),owner,request.sourceAccountId(),request.destinationAccountNumber(),amount);
        if(!matching.isEmpty()) return new Recovery(matching.getFirst(),candidate.sourceAccountId(),
            candidate.destinationAccountNumber(),candidate.amount());
        if(jdbc.queryForObject("SELECT COUNT(*) FROM transfer_recovery WHERE user_id=? AND state='OPEN'",Long.class,owner)>=50)
            throw error(HttpStatus.CONFLICT);
        jdbc.update("""
            INSERT INTO transfer_recovery(user_id,idempotency_key,source_account_id,destination_number,amount)
            VALUES (?,?,?,?,?)
            """,owner,key,request.sourceAccountId(),request.destinationAccountNumber(),amount);
        return candidate;
    }
    @Transactional(readOnly=true)
    public List<Recovery> list(long owner) {
        return jdbc.query("""
            SELECT r.idempotency_key,r.source_account_id,r.destination_number,r.amount
            FROM transfer_recovery r JOIN bank_accounts a ON a.id=r.source_account_id
            JOIN customers c ON a.customer_id=c.id
            WHERE r.user_id=? AND c.user_id=? AND r.state='OPEN' ORDER BY r.id DESC LIMIT 50
            """,(rs,n)->new Recovery(rs.getString(1),rs.getLong(2),rs.getString(3),
                rs.getBigDecimal(4).toPlainString()),owner,owner);
    }
    // Cancel and settlement use the same lock. Cancellation is definitive only if no
    // transaction has committed and LedgerService rejects this key from then on.
    @Transactional
    public void close(long owner,String key,boolean cancel) {
        validateKey(key);
        lockUser(owner);
        var stored=byKey(owner,key).stream().findFirst().orElseThrow(()->error(HttpStatus.NOT_FOUND));
        requireSource(owner,stored.payment().sourceAccountId());
        String state=cancel?"CANCELLED":"ACKNOWLEDGED";
        if(stored.state().equals(state)) return;
        if(!stored.state().equals("OPEN")) throw error(HttpStatus.CONFLICT);
        if(cancel) {
            if(hasPosting(owner,key)) throw error(HttpStatus.CONFLICT);
        } else {
            var p=stored.payment();
            ledger.transferReceipt(owner,p.sourceAccountId(),p.destinationAccountNumber(),new BigDecimal(p.amount()),key);
        }
        jdbc.update("UPDATE transfer_recovery SET state=?,closed_at=CURRENT_TIMESTAMP(6) WHERE user_id=? AND idempotency_key=?",state,owner,key);
    }
}
