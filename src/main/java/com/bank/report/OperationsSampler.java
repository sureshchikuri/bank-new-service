package com.bank.report;

import com.bank.security.ApiQuotaMetrics;
import com.zaxxer.hikari.HikariDataSource;
import io.micrometer.core.instrument.MeterRegistry;
import java.sql.SQLException;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import javax.sql.DataSource;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/** Reads local counters only. No connection checkout and no per-request data. */
@Component
@ConditionalOnProperty(name="bank.operations.enabled", havingValue="true")
public class OperationsSampler {
    private final MeterRegistry registry;
    private final DataSource datasource;
    private final ApiQuotaMetrics quota;
    private final String instanceId = UUID.randomUUID().toString();

    public OperationsSampler(MeterRegistry registry, DataSource datasource, ApiQuotaMetrics quota) {
        this.registry = registry;
        this.datasource = datasource;
        this.quota = quota;
    }

    String instanceId() { return instanceId; }

    public record HttpSummary(String operation,long requests,long clientErrors,long serverErrors,Double meanMs,Double recentMaxMs) {}
    public record Pool(int active,int idle,int pending,int total,int maximum) {}
    public record Acquisition(long count, Double meanMs, Double recentMaxMs, Long timeouts) {}
    record Sample(List<HttpSummary> http, Pool pool, ApiQuotaMetrics.Snapshot limits, Acquisition acquisition) {}

    Sample read() {
        var http = List.of(
            summary("Transfer submission", "/api/transactions/transfer-by-number"),
            summary("Transfer status lookup", "/api/transactions/transfer-status"));
        try {
            var hikari = datasource.unwrap(HikariDataSource.class);
            var bean = hikari.getHikariPoolMXBean();
            var pool = bean == null ? null : new Pool(bean.getActiveConnections(), bean.getIdleConnections(),
                bean.getThreadsAwaitingConnection(), bean.getTotalConnections(), hikari.getMaximumPoolSize());
            return new Sample(http, pool, quota.snapshot(), acquisition(hikari.getPoolName()));
        } catch (SQLException ex) {
            return new Sample(http, null, quota.snapshot(), null);
        }
    }

    private Acquisition acquisition(String pool) {
        if (pool == null) return null;
        var timer = registry.find("hikaricp.connections.acquire").tag("pool", pool).timer();
        if (timer == null) return null;
        var timeout = registry.find("hikaricp.connections.timeout").tag("pool", pool).counter();
        long count = timer.count();
        return new Acquisition(count, count == 0 ? null : timer.mean(TimeUnit.MILLISECONDS),
            count == 0 ? null : timer.max(TimeUnit.MILLISECONDS), timeout == null ? null : (long) timeout.count());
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
}
