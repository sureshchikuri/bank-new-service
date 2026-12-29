package com.bank.ledger;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class TransferRecoveryRetentionService {
    private final JdbcTemplate jdbc;
    private final int days;
    public TransferRecoveryRetentionService(JdbcTemplate jdbc,
            @Value("${bank.transfer-recovery.retention.days:90}") int days) {
        if(days<1 || days>3650) throw new IllegalArgumentException("Recovery retention days must be between 1 and 3650");
        this.jdbc=jdbc; this.days=days;
    }
    public record Result(int redacted) {}
    // No automatic deletion: redaction is an explicitly enabled, admin-initiated bounded batch.
    @Transactional
    public Result redact(long admin) {
        if(admin<=0 || jdbc.queryForList("SELECT id FROM bank_users WHERE id=? AND enabled=true AND role='ADMIN'",
            Long.class,admin).isEmpty()) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        var cutoff=Timestamp.from(Instant.now().minus(days,ChronoUnit.DAYS));
        var ids=jdbc.queryForList("""
            SELECT id FROM transfer_recovery
            WHERE state IN ('ACKNOWLEDGED','CANCELLED') AND redacted_at IS NULL AND closed_at<?
            ORDER BY closed_at,id LIMIT 100 FOR UPDATE SKIP LOCKED
            """,Long.class,cutoff);
        for(long id:ids) {
            jdbc.update("""
                UPDATE transfer_recovery SET destination_number=NULL,amount=NULL,redacted_at=CURRENT_TIMESTAMP(6)
                WHERE id=?
                """,id);
            // The administrator is the actual actor; do not attribute cleanup to the customer.
            jdbc.update("""
                INSERT INTO audit_events(actor_user_id,action_code,resource_type,resource_id)
                VALUES (?,'RECOVERY_REDACTED','TRANSFER_RECOVERY',?)
                """,admin,id);
        }
        return new Result(ids.size());
    }
}
