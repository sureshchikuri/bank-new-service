package com.bank.security;

import java.util.concurrent.atomic.LongAdder;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class ApiQuotaMetrics {
    private final LongAdder rejected = new LongAdder();
    private final LongAdder storeErrors = new LongAdder();
    private final String mode;
    private final int latencyWarningMs;
    private final int poolWarningPercent;

    public ApiQuotaMetrics(@Value("${bank.rate-limit.enabled:false}") boolean enabled,
                           @Value("${bank.rate-limit.store:local}") String store,
                           @Value("${bank.operations.latency-warning-ms:0}") int latencyWarningMs,
                           @Value("${bank.operations.pool-warning-percent:100}") int poolWarningPercent) {
        if (latencyWarningMs < 0 || poolWarningPercent < 1 || poolWarningPercent > 100) {
            throw new IllegalArgumentException("Invalid operational warning thresholds");
        }
        this.mode = enabled ? store : "disabled";
        this.latencyWarningMs = latencyWarningMs;
        this.poolWarningPercent = poolWarningPercent;
    }

    void rejected() { rejected.increment(); }
    void storeError() { storeErrors.increment(); }

    public record Snapshot(String mode, long rejected, long storeErrors, int latencyWarningMs, int poolWarningPercent) {}

    public Snapshot snapshot() {
        return new Snapshot(mode, rejected.sum(), storeErrors.sum(), latencyWarningMs, poolWarningPercent);
    }
}
