package com.bank.ledger;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
public class NumberTransferController {
    private final JdbcTemplate jdbc;
    private final LedgerService ledger;

    public NumberTransferController(JdbcTemplate jdbc, LedgerService ledger) {
        this.jdbc = jdbc;
        this.ledger = ledger;
    }

    public record Request(@NotNull @Positive Long sourceAccountId,
                          @NotNull @Pattern(regexp="[0-9]{12}") String destinationAccountNumber,
                          @NotNull @DecimalMin("0.01") @Digits(integer=17,fraction=2) BigDecimal amount) {
        @Override public String toString() { return "Transfer[REDACTED]"; }
    }

    @PostMapping("/api/transactions/transfer-by-number")
    @PreAuthorize("hasRole('CUSTOMER')")
    public LedgerService.Receipt transfer(@AuthenticationPrincipal Jwt jwt,
            @RequestHeader("Idempotency-Key") String key, @Valid @RequestBody Request request) {
        long owner = owner(jwt);
        long target = resolveTarget(owner, request);
        return ledger.execute(owner, LedgerService.Operation.TRANSFER, request.sourceAccountId(),
            target, request.amount(), key);
    }

    // POST keeps the account number and key out of URLs. This endpoint never settles a payment.
    @PostMapping("/api/transactions/transfer-status")
    @PreAuthorize("hasRole('CUSTOMER')")
    public LedgerService.Receipt status(@AuthenticationPrincipal Jwt jwt,
            @RequestHeader("Idempotency-Key") String key, @Valid @RequestBody Request request) {
        long owner = owner(jwt);
        long target = resolveTarget(owner, request);
        return ledger.transferReceipt(owner, request.sourceAccountId(), target, request.amount(), key);
    }

    private long owner(Jwt jwt) {
        long owner;
        try {
            owner = Long.parseLong(jwt.getSubject());
            if (owner <= 0) throw new NumberFormatException();
        } catch (NumberFormatException e) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
        return owner;
    }

    private long resolveTarget(long owner, Request request) {
        // Resolve only in the context of an owned source. Never expose recipient details.
        var targets = jdbc.query("""
            SELECT dest.id FROM bank_accounts dest
            JOIN bank_accounts src ON src.id=?
            JOIN customers c ON src.customer_id=c.id
            WHERE c.user_id=? AND dest.account_number=? AND dest.id<>src.id
            """, (rs,n) -> rs.getLong(1), request.sourceAccountId(), owner, request.destinationAccountNumber());
        if (targets.size()!=1) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        return targets.getFirst();
    }
}
