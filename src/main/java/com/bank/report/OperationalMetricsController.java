package com.bank.report;

import com.bank.security.ApiQuotaMetrics;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import com.bank.report.OperationsSampler.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/admin/monitoring/operations")
@PreAuthorize("hasRole('ADMIN')")
@ConditionalOnProperty(name="bank.operations.enabled",havingValue="true")
public class OperationalMetricsController {
    private final JdbcTemplate jdbc;
    private final OperationsSampler sampler;
    private final Optional<PerformanceWatcher> watcher;
    private final Optional<ServerReports> reports;

    public OperationalMetricsController(JdbcTemplate jdbc, OperationsSampler sampler, Optional<PerformanceWatcher> watcher,
                                        Optional<ServerReports> reports) {
        this.reports = reports;
        this.jdbc = jdbc;
        this.sampler = sampler;
        this.watcher = watcher;
    }

    public record Snapshot(Instant observedAt, List<HttpSummary> http, Pool pool, String instanceId,
                           ApiQuotaMetrics.Snapshot limits, Acquisition acquisition, PerformanceWatcher.Status watch,
                           ServerReports.Fleet fleet) {}

    @GetMapping
    public ResponseEntity<Snapshot> snapshot(@AuthenticationPrincipal Jwt jwt) {
        long actor;
        try { actor=Long.parseLong(jwt.getSubject()); }
        catch(NumberFormatException e) { throw new ResponseStatusException(HttpStatus.FORBIDDEN); }
        if(actor<=0 || jdbc.query("SELECT id FROM bank_users WHERE id=? AND role='ADMIN' AND enabled=true",
            (rs,n)->rs.getLong(1),actor).isEmpty())throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        var sample = sampler.read();
        var result = new Snapshot(Instant.now(), sample.http(), sample.pool(), sampler.instanceId(),
            sample.limits(), sample.acquisition(), watcher.map(PerformanceWatcher::status).orElse(null),
            reports.map(ServerReports::read).orElse(null));
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(result);
    }
}
