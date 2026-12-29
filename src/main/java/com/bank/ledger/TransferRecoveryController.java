package com.bank.ledger;

import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/transactions/transfer-recovery")
@PreAuthorize("hasRole('CUSTOMER')")
public class TransferRecoveryController {
    private final TransferRecoveryService recovery;
    public TransferRecoveryController(TransferRecoveryService recovery) { this.recovery=recovery; }
    private long owner(Jwt jwt) {
        try {
            long id=Long.parseLong(jwt.getSubject());
            if(id<=0) throw new NumberFormatException();
            return id;
        } catch(NumberFormatException ex) { throw new ResponseStatusException(HttpStatus.FORBIDDEN); }
    }
    @PostMapping
    public TransferRecoveryService.Recovery prepare(@AuthenticationPrincipal Jwt jwt,
            @RequestHeader("Idempotency-Key") String key,@Valid @RequestBody NumberTransferController.Request request) {
        return recovery.prepare(owner(jwt),key,request);
    }
    @GetMapping
    public List<TransferRecoveryService.Recovery> list(@AuthenticationPrincipal Jwt jwt) {
        return recovery.list(owner(jwt));
    }
    @PostMapping("/acknowledge")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void acknowledge(@AuthenticationPrincipal Jwt jwt,@RequestHeader("Idempotency-Key") String key) {
        recovery.close(owner(jwt),key,false);
    }
    @PostMapping("/cancel")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void cancel(@AuthenticationPrincipal Jwt jwt,@RequestHeader("Idempotency-Key") String key) {
        recovery.close(owner(jwt),key,true);
    }
}
