package com.bank.security;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.Base64;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import javax.sql.DataSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/** A short, independent transaction completes before authentication or business logic. */
final class SharedApiQuota {
    private final JdbcTemplate jdbc;
    private final TransactionTemplate transaction;
    private final SecretKeySpec key;
    private final int limit;
    private final int maxClients;

    SharedApiQuota(DataSource source, String encodedKey, int limit, int maxClients) {
        byte[] raw = Base64.getDecoder().decode(encodedKey);
        if (raw.length != 32 || limit < 1 || maxClients < 1) {
            throw new IllegalArgumentException("Shared API quota needs a 32-byte key and positive limits");
        }
        key = new SecretKeySpec(raw, "HmacSHA256");
        this.limit = limit;
        this.maxClients = maxClients;
        jdbc = new JdbcTemplate(source);
        transaction = new TransactionTemplate(new JdbcTransactionManager(source));
        transaction.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        transaction.setTimeout(3);
    }

    boolean allow(String address) {
        byte[] tag = clientTag(address);
        return Boolean.TRUE.equals(transaction.execute(status -> consume(tag)));
    }

    private byte[] clientTag(String address) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(key);
            return mac.doFinal(address.getBytes(StandardCharsets.UTF_8));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Cannot initialize API quota", e);
        }
    }

    private long minute() {
        return jdbc.queryForObject("SELECT UNIX_TIMESTAMP() DIV 60", Long.class);
    }

    private boolean consume(byte[] tag) {
        long window = minute();
        // Existing clients never take the shared admission lock.
        if (increment(window, tag)) return true;
        if (exists(window, tag)) {
            // Another transaction may have inserted this client between the two statements.
            return increment(window, tag);
        }

        var current = jdbc.queryForObject(
            "SELECT window_minute, clients FROM api_quota_window WHERE singleton_id=1 FOR UPDATE",
            (rs, row) -> new Window(rs.getLong(1), rs.getInt(2)));
        window = minute();
        if (current.minute() > window) return false;
        if (increment(window, tag)) return true;
        if (exists(window, tag)) return false;
        int count = current.minute() == window ? current.clients() : 0;
        if (count >= maxClients) return false;

        // Retire old tags in indexed, bounded batches as new clients arrive.
        jdbc.update("DELETE FROM api_quota_clients WHERE window_minute < ? ORDER BY window_minute,client_tag LIMIT 2", window);
        jdbc.update("INSERT INTO api_quota_clients(window_minute,client_tag,accepted) VALUES (?,?,1)", window, tag);
        jdbc.update("UPDATE api_quota_window SET window_minute=?,clients=? WHERE singleton_id=1", window, count + 1);
        return true;
    }

    private record Window(long minute, int clients) {}

    private boolean increment(long window, byte[] tag) {
        return jdbc.update("""
            UPDATE api_quota_clients SET accepted=accepted+1
            WHERE window_minute=? AND client_tag=? AND accepted<?
            """, window, tag, limit) == 1;
    }

    private boolean exists(long window, byte[] tag) {
        return jdbc.queryForObject("""
            SELECT COUNT(*) FROM api_quota_clients WHERE window_minute=? AND client_tag=?
            """, Integer.class, window, tag) == 1;
    }
}
