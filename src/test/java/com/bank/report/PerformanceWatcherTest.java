package com.bank.report;

import com.bank.report.OperationsSampler.*;
import com.bank.report.PerformanceWatcher.Signal;
import com.bank.security.ApiQuotaMetrics;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(OutputCaptureExtension.class)
class PerformanceWatcherTest {
    private final OperationsSampler sampler = mock(OperationsSampler.class);
    private final PerformanceWatcher watcher = new PerformanceWatcher(sampler);
    private final Pool healthy = new Pool(1, 3, 0, 4, 4);

    private Sample sample(Pool pool, int threshold, long errors) {
        return new Sample(List.of(
            new HttpSummary("Transfer submission", 1, 0, 0, 5.0, 100.0),
            new HttpSummary("Transfer status lookup", 1, 0, 0, 4.0, 99.0)),
            pool, new ApiQuotaMetrics.Snapshot("mysql", 0, errors, threshold, 75),
            new Acquisition(2, 0.1, 0.2, errors));
    }

    @Test
    void signalsOnlyEnterAndLeaveOnceAtThreshold(CapturedOutput output) {
        var busy = sample(new Pool(3, 1, 0, 4, 4), 100, 0);
        when(sampler.read()).thenReturn(busy, busy, sample(healthy, 0, 0));
        assertNull(watcher.status().sampledAt());
        watcher.sample();
        assertEquals(List.of(Signal.TRANSFER_LATENCY, Signal.POOL_PRESSURE), watcher.status().active());
        watcher.sample();
        assertEquals(2, watcher.status().transitions());
        watcher.sample();
        assertTrue(watcher.status().active().isEmpty());
        assertEquals(4, watcher.status().transitions());
        assertEquals(2, output.getAll().lines().filter(s -> s.contains("BANK_PERFORMANCE state=ACTIVE")).count());
        assertEquals(2, output.getAll().lines().filter(s -> s.contains("BANK_PERFORMANCE state=CLEARED")).count());
    }

    @Test
    void detectsWaitingClientsAndCounterDeltas() {
        when(sampler.read()).thenReturn(sample(new Pool(1, 0, 1, 1, 4), 99, 1),
            sample(null, 101, 1), sample(healthy, 101, 1));
        watcher.sample();
        assertEquals(List.of(Signal.TRANSFER_LATENCY, Signal.LOOKUP_LATENCY, Signal.POOL_PRESSURE,
            Signal.ACQUISITION_TIMEOUT, Signal.QUOTA_STORE_ERROR), watcher.status().active());
        watcher.sample();
        assertEquals(List.of(Signal.POOL_PRESSURE, Signal.POOL_UNAVAILABLE), watcher.status().active());
        watcher.sample();
        assertTrue(watcher.status().active().isEmpty());
    }

    @Test
    void failedSampleKeepsWarningsAndOmitsExceptionText(CapturedOutput output) {
        when(sampler.read()).thenReturn(sample(healthy, 100, 0))
            .thenThrow(new IllegalStateException("synthetic-private-marker"))
            .thenReturn(sample(healthy, 0, 0));
        watcher.sample();
        watcher.sample();
        assertEquals(List.of(Signal.TRANSFER_LATENCY, Signal.SAMPLE_FAILURE), watcher.status().active());
        watcher.sample();
        assertTrue(watcher.status().active().isEmpty());
        assertFalse(output.getAll().contains("synthetic-private-marker"));
    }
}
