package com.bank.admin;

import com.bank.loan.LoanEmiCalculator;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/admin")
@PreAuthorize("hasRole('ADMIN')")
public class AdminQueueController {
    private final JdbcTemplate jdbc;

    public AdminQueueController(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public record Customer(long id, String fullName, String kycStatus) {
        @Override public String toString() { return "Customer[REDACTED]"; }
    }
    public record Account(long id, String ending, String type, String status) {}
    public record Cheque(long id, String number, String status) {
        @Override public String toString() { return "Cheque[REDACTED]"; }
    }
    public record Application(long id, String type, BigDecimal principal, int tenureMonths,
                              BigDecimal annualRate, BigDecimal emi) {}

    private static void validate(long afterId, int limit) {
        if (afterId < 0 || limit < 1 || limit > 100)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
    }

    @GetMapping("/customers/pending")
    public List<Customer> customers(@RequestParam(defaultValue="0") long afterId,
                                    @RequestParam(defaultValue="20") int limit) {
        validate(afterId, limit);
        return jdbc.query("""
            SELECT id,full_name,kyc_status FROM customers
            WHERE kyc_status='PENDING' AND id>? ORDER BY id LIMIT ?
            """, (r,n) -> new Customer(r.getLong(1),r.getString(2),r.getString(3)), afterId, limit);
    }

    @GetMapping("/accounts/pending")
    public List<Account> accounts(@RequestParam(defaultValue="FROZEN") String status,
                                   @RequestParam(defaultValue="0") long afterId,
                                   @RequestParam(defaultValue="20") int limit) {
        validate(afterId, limit);
        if (!List.of("ACTIVE","FROZEN").contains(status))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        return jdbc.query("""
            SELECT id,RIGHT(account_number,4),account_type,status FROM bank_accounts
            WHERE status=? AND id>? ORDER BY id LIMIT ?
            """, (r,n) -> new Account(r.getLong(1),r.getString(2),r.getString(3),r.getString(4)),
            status,afterId,limit);
    }

    @GetMapping("/cheques/pending")
    public List<Cheque> cheques(@RequestParam(defaultValue="0") long afterId,
                                @RequestParam(defaultValue="20") int limit) {
        validate(afterId, limit);
        return jdbc.query("""
            SELECT id,cheque_number,status FROM cheques
            WHERE status='PRESENTED' AND id>? ORDER BY id LIMIT ?
            """, (r,n) -> new Cheque(r.getLong(1),r.getString(2),r.getString(3)), afterId,limit);
    }

    @GetMapping("/loans/pending")
    public List<Application> loans(@RequestParam(defaultValue="0") long afterId,
                                    @RequestParam(defaultValue="20") int limit) {
        validate(afterId, limit);
        LocalDate today = LocalDate.now(ZoneId.of("Asia/Kolkata"));
        // Never guess a rate when policy windows overlap. Approval revalidates the terms.
        return jdbc.query("""
            SELECT l.id,l.loan_type,l.principal,l.tenure_months,
                (SELECT CASE WHEN COUNT(*)=1 AND l.principal BETWEEN MIN(p.minimum_principal) AND MAX(p.maximum_principal)
                         AND l.tenure_months BETWEEN MIN(p.minimum_months) AND MAX(p.maximum_months)
                         THEN MIN(p.annual_rate) END
                 FROM loan_product_policies p WHERE p.loan_type=l.loan_type AND p.approval_status='APPROVED'
                 AND p.effective_from<=? AND p.effective_until_exclusive>?) AS rate
            FROM loans l WHERE l.status='APPLIED' AND l.id>? ORDER BY l.id LIMIT ?
            """, (r,n) -> {
                BigDecimal rate = r.getBigDecimal(5), principal = r.getBigDecimal(3);
                int months = r.getInt(4);
                return new Application(r.getLong(1),r.getString(2),principal,months,rate,
                    rate == null ? null : LoanEmiCalculator.monthly(principal,rate,months));
            }, today,today,afterId,limit);
    }
}
