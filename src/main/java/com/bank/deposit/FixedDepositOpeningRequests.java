package com.bank.deposit;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.nio.charset.StandardCharsets;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;

@Service
@Transactional(propagation = Propagation.MANDATORY)
public class FixedDepositOpeningRequests {
    private final JdbcTemplate jdbc;
    public FixedDepositOpeningRequests(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    public record Reservation(long id, Long fixedDepositId) {}
    private record Stored(long id, long accountId, BigDecimal principal, int tenure, Long depositId) {}

    // Caller must authenticate user, validate ownership and finish posting in the same transaction.
    public Reservation reserve(long userId, String key, long accountId, BigDecimal principal,
                               int tenureDays, LocalDate opening) {
        if (userId <= 0 || accountId <= 0 || key == null ||
            !key.matches("[A-Za-z0-9._:-]{1,128}") || opening == null ||
            tenureDays < 7 || tenureDays > 3660) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        FixedDepositPolicy.validate(principal, opening, opening.plusDays(tenureDays));
        byte[] bytes = key.getBytes(StandardCharsets.US_ASCII);
        jdbc.update("""
            INSERT INTO fixed_deposit_opening_requests(user_id,request_key,account_id,principal,tenure_days)
            SELECT ?,?,?,?,? FROM bank_accounts a JOIN customers c ON c.id=a.customer_id
            WHERE a.id=? AND c.user_id=?
            ON DUPLICATE KEY UPDATE id=fixed_deposit_opening_requests.id
            """, userId, bytes, accountId, principal, tenureDays, accountId, userId);
        var rows = jdbc.query("""
            SELECT id,account_id,principal,tenure_days,fixed_deposit_id
            FROM fixed_deposit_opening_requests WHERE user_id=? AND request_key=? FOR UPDATE
            """, (rs,n) -> new Stored(rs.getLong(1),rs.getLong(2),rs.getBigDecimal(3),
                rs.getInt(4),rs.getObject(5,Long.class)), userId,bytes);
        if (rows.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        var row = rows.getFirst();
        if (row.accountId()!=accountId || row.principal().compareTo(principal)!=0 || row.tenure()!=tenureDays)
            throw new ResponseStatusException(HttpStatus.CONFLICT,"Request key already used");
        return new Reservation(row.id(),row.depositId());
    }

    public void complete(long userId, long requestId, long depositId) {
        int changed = jdbc.update("""
            UPDATE fixed_deposit_opening_requests r JOIN fixed_deposits d
            ON d.id=? AND d.account_id=r.account_id AND d.principal=r.principal
                AND DATEDIFF(d.matures_on,d.opened_on)=r.tenure_days
            SET r.fixed_deposit_id=d.id
            WHERE r.id=? AND r.user_id=? AND r.fixed_deposit_id IS NULL
            """,depositId,requestId,userId);
        if (changed!=1) throw new IllegalStateException("Cannot complete fixed deposit request");
    }
}
