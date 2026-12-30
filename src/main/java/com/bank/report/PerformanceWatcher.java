package com.bank.report;

import java.time.Instant;
import java.util.EnumSet;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@EnableScheduling
@ConditionalOnProperty(name={"bank.operations.enabled", "bank.operations.watch.enabled"}, havingValue="true")
public class PerformanceWatcher {
    private static final Logger log = LoggerFactory.getLogger(PerformanceWatcher.class);
    private final OperationsSampler sampler;
    private volatile Status latest = new Status(null, 0, List.of());
    private long timeouts;
    private long storeErrors;

    public enum Signal {
        TRANSFER_LATENCY, LOOKUP_LATENCY, POOL_PRESSURE, POOL_UNAVAILABLE,
        ACQUISITION_TIMEOUT, QUOTA_STORE_ERROR, SAMPLE_FAILURE
    }
    public record Status(Instant sampledAt, long transitions, List<Signal> active) {}

    public PerformanceWatcher(OperationsSampler sampler) { this.sampler = sampler; }

    Status status() { return latest; }

    @Scheduled(fixedDelayString="${bank.operations.watch.delay-ms:30000}")
    public synchronized void sample() {
        var active = EnumSet.noneOf(Signal.class);
        try {
            var data = sampler.read();
            var limits = data.limits();
            int threshold = limits.latencyWarningMs();
            if (threshold > 0) {
                for (var metric : data.http()) {
                    if (metric.recentMaxMs() == null || metric.recentMaxMs() < threshold) continue;
                    switch (metric.operation()) {
                        case "Transfer submission" -> active.add(Signal.TRANSFER_LATENCY);
                        case "Transfer status lookup" -> active.add(Signal.LOOKUP_LATENCY);
                    }
                }
            }
            var pool = data.pool();
            if (pool == null || pool.maximum() <= 0) {
                active.add(Signal.POOL_UNAVAILABLE);
                if (latest.active().contains(Signal.POOL_PRESSURE)) active.add(Signal.POOL_PRESSURE);
            } else if (pool.pending() > 0 || 100L * pool.active() >= (long) pool.maximum() * limits.poolWarningPercent()) {
                active.add(Signal.POOL_PRESSURE);
            }
            var acquisition = data.acquisition();
            if (acquisition != null && acquisition.timeouts() != null) {
                if (acquisition.timeouts() > timeouts) active.add(Signal.ACQUISITION_TIMEOUT);
                timeouts = acquisition.timeouts();
            } else if (latest.active().contains(Signal.ACQUISITION_TIMEOUT)) {
                active.add(Signal.ACQUISITION_TIMEOUT);
            }
            if (limits.storeErrors() > storeErrors) active.add(Signal.QUOTA_STORE_ERROR);
            storeErrors = limits.storeErrors();
        } catch (RuntimeException unavailable) {
            // A failed sample cannot prove recovery. Never log arbitrary exception text.
            active.clear();
            active.addAll(latest.active());
            active.add(Signal.SAMPLE_FAILURE);
        }

        long transitions = latest.transitions();
        for (Signal signal : Signal.values()) {
            if (active.contains(signal) == latest.active().contains(signal)) continue;
            transitions++;
            if (active.contains(signal)) {
                log.warn("BANK_PERFORMANCE state=ACTIVE signal={} instance={}", signal, sampler.instanceId());
            } else {
                log.info("BANK_PERFORMANCE state=CLEARED signal={} instance={}", signal, sampler.instanceId());
            }
        }
        latest = new Status(Instant.now(), transitions, List.copyOf(active));
    }
}
