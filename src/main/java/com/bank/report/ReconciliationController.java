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
@RequestMapping("/api/admin/reconciliation")
@PreAuthorize("hasRole('ADMIN')")
@ConditionalOnProperty(name="bank.reconciliation.enabled",havingValue="true")
public class ReconciliationController {
    private final ReconciliationService service;
    public ReconciliationController(ReconciliationService service){this.service=service;}
    private long actor(Jwt jwt){
        try{return Long.parseLong(jwt.getSubject());}
        catch(NumberFormatException e){throw new ResponseStatusException(HttpStatus.FORBIDDEN);}
    }
    @GetMapping("/runs")
    public ResponseEntity<List<ReconciliationService.Run>> runs(@AuthenticationPrincipal Jwt jwt,
        @RequestParam(defaultValue="0") long beforeId,@RequestParam(defaultValue="20") int limit){
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.runs(actor(jwt),beforeId,limit));
    }
    @GetMapping("/runs/{id}/findings")
    public ResponseEntity<List<ReconciliationService.Finding>> findings(@AuthenticationPrincipal Jwt jwt,@PathVariable long id,
        @RequestParam(defaultValue="0") long afterId,@RequestParam(defaultValue="50") int limit){
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.findings(actor(jwt),id,afterId,limit));
    }
    @PostMapping("/advance")
    public ResponseEntity<ReconciliationService.Run> advance(@AuthenticationPrincipal Jwt jwt,
        @RequestParam long expectedRunId,@RequestParam boolean startNew){
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.advance(actor(jwt),expectedRunId,startNew));
    }
}
