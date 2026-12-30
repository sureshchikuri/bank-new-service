package com.bank.report;

import com.bank.report.PerformanceWatcher.Signal;
import jakarta.annotation.PreDestroy;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** Optional, latest-only diagnostic snapshots. No writes on the transfer or sampling threads. */
@Component
@ConditionalOnProperty(name={"bank.operations.enabled", "bank.operations.watch.enabled",
    "bank.operations.reports.enabled"}, havingValue="true")
public class ServerReports {
    private static final Logger log = LoggerFactory.getLogger(ServerReports.class);
    private static final int LIMIT = 50;
    private final JdbcTemplate jdbc;
    private final PerformanceWatcher watcher;
    private final String instance;
    private final long delayMs;
    private final long staleAfter;
    private final int minimum;
    private long started;
    private boolean belowMinimum;
    private final ScheduledExecutorService writer = Executors.newSingleThreadScheduledExecutor(
        Thread.ofPlatform().daemon().name("bank-server-reports").factory());

    // Accessed only by the single writer. Never refresh an old sample's timestamp.
    private PerformanceWatcher.Status published;
    private boolean failed;

    public ServerReports(JdbcTemplate jdbc, PerformanceWatcher watcher, OperationsSampler sampler,
                         @Value("${bank.operations.watch.delay-ms:30000}") long delayMs,
                         @Value("${bank.operations.reports.minimum:0}") int minimum) {
        if (minimum < 0) throw new IllegalArgumentException("Reporting minimum must be nonnegative");
        this.minimum = minimum;
        if (delayMs < 1000 || delayMs > 3600000) {
            throw new IllegalArgumentException("Shared reporting requires a sample interval from 1 second to 1 hour");
        }
        this.jdbc = jdbc;
        this.watcher = watcher;
        this.instance = UUID.fromString(sampler.instanceId()).toString();
        this.delayMs = delayMs;
        this.staleAfter = Math.max(5, (3 * delayMs + 999) / 1000);
    }

    @EventListener(ApplicationReadyEvent.class)
    public void start() {
        started = System.nanoTime();
        writer.scheduleWithFixedDelay(this::publish, 0, delayMs, TimeUnit.MILLISECONDS);
    }

    @PreDestroy
    public void stop() { writer.shutdownNow(); }

    void publish() {
        try {
            var sample = watcher.status();
            if (sample.sampledAt() != null && !sample.equals(published)) write(sample);
            if (minimum > 0 && System.nanoTime() - started >= TimeUnit.SECONDS.toNanos(staleAfter)) {
                checkCoverage();
            }
            if (failed) log.info("BANK_REPORTS state=RESUMED instance={}", instance);
            failed = false;
        } catch (RuntimeException unavailable) {
            if (!failed) log.warn("BANK_REPORTS state=UNAVAILABLE instance={}", instance);
            failed = true;
        }
    }

    private void write(PerformanceWatcher.Status sample) {
        String signals = sample.active().stream().map(Enum::name).collect(Collectors.joining(","));
        jdbc.update("""
            INSERT INTO operation_reports (instance_id, sampled_at, stale_after, transitions, signals)
            VALUES (?, UNIX_TIMESTAMP() - ?, ?, ?, ?) AS incoming
            ON DUPLICATE KEY UPDATE sampled_at=incoming.sampled_at, stale_after=incoming.stale_after,
                transitions=incoming.transitions, signals=incoming.signals
            """, ps -> {
            // Include sample age and pool wait; use database time for cross-process comparisons.
            long lag = Math.max(0, Duration.between(sample.sampledAt(), Instant.now()).toSeconds());
            ps.setString(1, instance);
            ps.setLong(2, lag);
            ps.setLong(3, staleAfter);
            ps.setLong(4, sample.transitions());
            ps.setString(5, signals);
        });
        published = sample;
        jdbc.update("DELETE FROM operation_reports WHERE sampled_at < UNIX_TIMESTAMP() - 86400 ORDER BY sampled_at LIMIT 100");
    }

    // Called from the single writer after startup grace, even if sampling stalls.
    void checkCoverage() {
        long recent = jdbc.queryForObject("""
            SELECT COUNT(*) FROM operation_reports
            WHERE sampled_at BETWEEN UNIX_TIMESTAMP() - 10800 AND UNIX_TIMESTAMP()
              AND UNIX_TIMESTAMP() - sampled_at < stale_after
            """, Long.class);
        boolean missing = recent < minimum;
        if (missing == belowMinimum) return;
        belowMinimum = missing;
        if (missing) {
            log.warn("BANK_COVERAGE state=LOW recent={} minimum={} instance={}", recent, minimum, instance);
        } else {
            log.info("BANK_COVERAGE state=RESTORED recent={} minimum={} instance={}", recent, minimum, instance);
        }
    }

    public record Report(UUID instanceId, long ageSeconds, boolean stale, long transitions, List<Signal> active) {}
    public record Coverage(long recent, int minimum) {}
    private record Entry(Report report, long recent) {}
    public record Fleet(boolean available, boolean truncated, List<Report> instances, Coverage coverage) {}

    Fleet read() {
        try {
            var rows = jdbc.query("""
                SELECT instance_id, UNIX_TIMESTAMP() - sampled_at AS age_seconds, stale_after, transitions, signals,
                    SUM(UNIX_TIMESTAMP() - sampled_at < stale_after) OVER () AS recent_count
                FROM operation_reports
                WHERE sampled_at BETWEEN UNIX_TIMESTAMP() - 86400 AND UNIX_TIMESTAMP()
                ORDER BY sampled_at DESC, instance_id DESC LIMIT ?
                """, (rs, i) -> {
                long age = rs.getLong("age_seconds");
                String signals = rs.getString("signals");
                List<Signal> active = signals.isEmpty() ? List.of()
                    : Arrays.stream(signals.split(",")).map(Signal::valueOf).distinct().toList();
                var report = new Report(UUID.fromString(rs.getString("instance_id")), age, age >= rs.getLong("stale_after"),
                    rs.getLong("transitions"), active);
                return new Entry(report, rs.getLong("recent_count"));
            }, LIMIT + 1);
            return new Fleet(true, rows.size() > LIMIT, rows.stream().limit(LIMIT).map(Entry::report).toList(),
                new Coverage(rows.isEmpty() ? 0 : rows.getFirst().recent(), minimum));
        } catch (RuntimeException unavailable) {
            // A partial rollout or failed read must not look like a healthy empty fleet.
            return new Fleet(false, false, List.of(), null);
        }
    }
}
