package com.bank.ledger;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/admin/transfer-recovery")
@PreAuthorize("hasRole('ADMIN')")
@ConditionalOnProperty(name="bank.transfer-recovery.retention.enabled",havingValue="true")
public class TransferRecoveryRetentionController {
    private final TransferRecoveryRetentionService retention;
    public TransferRecoveryRetentionController(TransferRecoveryRetentionService retention) {
        this.retention=retention;
    }
    @PostMapping("/redact")
    public TransferRecoveryRetentionService.Result redact(@AuthenticationPrincipal Jwt jwt) {
        try { return retention.redact(Long.parseLong(jwt.getSubject())); }
        catch(NumberFormatException ex) { throw new ResponseStatusException(HttpStatus.FORBIDDEN); }
    }
}
