package com.bank.report;

import com.bank.security.ApiQuotaMetrics;
import com.zaxxer.hikari.HikariDataSource;
import io.micrometer.core.instrument.MeterRegistry;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import javax.sql.DataSource;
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
    private final MeterRegistry registry;
    private final DataSource datasource;
    private final ApiQuotaMetrics quota;
    // Not a host name or infrastructure identifier; random for this process lifetime.
    private final String instanceId=UUID.randomUUID().toString();
    public OperationalMetricsController(JdbcTemplate jdbc,MeterRegistry registry,DataSource datasource,ApiQuotaMetrics quota) {
        this.quota=quota;
        this.jdbc=jdbc;this.registry=registry;this.datasource=datasource;
    }
    public record HttpSummary(String operation,long requests,long clientErrors,long serverErrors,Double meanMs,Double recentMaxMs) {}
    public record Pool(int active,int idle,int pending,int total,int maximum) {}
    public record Snapshot(Instant observedAt,List<HttpSummary> http,Pool pool,String instanceId,ApiQuotaMetrics.Snapshot limits) {}

    @GetMapping
    public ResponseEntity<Snapshot> snapshot(@AuthenticationPrincipal Jwt jwt) {
        long actor;
        try { actor=Long.parseLong(jwt.getSubject()); }
        catch(NumberFormatException e) { throw new ResponseStatusException(HttpStatus.FORBIDDEN); }
        if(actor<=0 || jdbc.query("SELECT id FROM bank_users WHERE id=? AND role='ADMIN' AND enabled=true",
            (rs,n)->rs.getLong(1),actor).isEmpty())throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        var result=new Snapshot(Instant.now(),List.of(
            summary("Transfer submission","/api/transactions/transfer-by-number"),
            summary("Transfer status lookup","/api/transactions/transfer-status")),pool(),instanceId,quota.snapshot());
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(result);
    }
    private HttpSummary summary(String operation,String route) {
        long count=0,clientErrors=0,serverErrors=0;
        double total=0,max=0;
        // Only fixed route templates and aggregate counters are returned, never meter tags,
        // raw URLs, account/customer IDs, exception names, or request bodies.
        for(var timer:registry.find("http.server.requests").tags("uri",route,"method","POST").timers()) {
            long n=timer.count();
            count+=n;
            String code=timer.getId().getTag("status");
            if(code!=null && code.matches("4[0-9]{2}"))clientErrors+=n;
            if(code!=null && code.matches("5[0-9]{2}"))serverErrors+=n;
            total+=timer.totalTime(TimeUnit.MILLISECONDS);
            max=Math.max(max,timer.max(TimeUnit.MILLISECONDS));
        }
        return new HttpSummary(operation,count,clientErrors,serverErrors,count==0?null:total/count,count==0?null:max);
    }
    private Pool pool() {
        try {
            var hikari=datasource.unwrap(HikariDataSource.class);
            var bean=hikari.getHikariPoolMXBean();
            return bean==null?null:new Pool(bean.getActiveConnections(),bean.getIdleConnections(),
                bean.getThreadsAwaitingConnection(),bean.getTotalConnections(),hikari.getMaximumPoolSize());
        } catch(SQLException e) { return null; }
    }
}
