package com.bank.report;

import java.util.List;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.*;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/admin/monitoring")
@PreAuthorize("hasRole('ADMIN')")
@ConditionalOnProperty(name="bank.monitoring.enabled",havingValue="true")
public class LedgerMonitoringController {
    private final LedgerMonitoringService service;
    public LedgerMonitoringController(LedgerMonitoringService service) { this.service=service; }
    private long actor(Jwt jwt) {
        try { long id=Long.parseLong(jwt.getSubject()); if(id<=0)throw new NumberFormatException(); return id; }
        catch(NumberFormatException e) { throw new ResponseStatusException(HttpStatus.FORBIDDEN); }
    }
    @GetMapping("/transactions")
    public ResponseEntity<List<LedgerMonitoringService.TransactionCheck>> transactions(
        @AuthenticationPrincipal Jwt jwt,@RequestParam(defaultValue="0") long afterId,
        @RequestParam(defaultValue="50") int limit) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.transactions(actor(jwt),afterId,limit));
    }
    @GetMapping("/accounts")
    public ResponseEntity<List<LedgerMonitoringService.AccountCheck>> accounts(
        @AuthenticationPrincipal Jwt jwt,@RequestParam(defaultValue="0") long afterId,
        @RequestParam(defaultValue="50") int limit) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.accounts(actor(jwt),afterId,limit));
    }
}
