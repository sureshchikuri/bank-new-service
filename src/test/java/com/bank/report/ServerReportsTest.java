package com.bank.report;

import com.bank.report.PerformanceWatcher.Signal;
import com.bank.report.PerformanceWatcher.Status;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Transactional;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@EnabledIfEnvironmentVariable(named="BANK_TEST_DB_URL", matches="jdbc:mysql:.*")
@SpringBootTest(classes=ServerReportsTest.Config.class, webEnvironment=SpringBootTest.WebEnvironment.NONE)
@Transactional
class ServerReportsTest {
    @Configuration @EnableAutoConfiguration
    static class Config {}

    @DynamicPropertySource static void database(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BANK_TEST_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BANK_TEST_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BANK_TEST_DB_PASSWORD"));
    }

    @Autowired JdbcTemplate jdbc;
    private final PerformanceWatcher watcher = mock(PerformanceWatcher.class);
    private final OperationsSampler sampler = mock(OperationsSampler.class);
    private final UUID id = UUID.randomUUID();
    private ServerReports reports;

    @BeforeEach void setup() {
        when(sampler.instanceId()).thenReturn(id.toString());
        reports = new ServerReports(jdbc, watcher, sampler, 1000, 2);
    }

    @AfterEach void cleanup() { reports.stop(); }

    @Test void onlyNewSamplesRefreshTheProcessReport() {
        when(watcher.status()).thenReturn(new Status(null, 0, List.of()),
            new Status(Instant.now(), 1, List.of(Signal.POOL_PRESSURE)));
        reports.publish();
        assertTrue(reports.read().instances().isEmpty());
        reports.publish();
        var row = reports.read().instances().getFirst();
        assertEquals(id, row.instanceId());
        assertEquals(List.of(Signal.POOL_PRESSURE), row.active());
        assertFalse(row.stale());

        jdbc.update("UPDATE operation_reports SET sampled_at=UNIX_TIMESTAMP()-20 WHERE instance_id=?", id.toString());
        reports.publish();
        assertTrue(reports.read().instances().getFirst().stale());
        when(watcher.status()).thenReturn(new Status(Instant.now(), 2, List.of()));
        reports.publish();
        var rows = reports.read().instances();
        assertEquals(1, rows.size());
        assertEquals(2, rows.getFirst().transitions());
        assertTrue(rows.getFirst().active().isEmpty());
        assertFalse(rows.getFirst().stale());
    }

    @Test void boundsResultsAndReclaimsOldReportsInBatches() {
        for (int i = 0; i < 152; i++) {
            jdbc.update("INSERT INTO operation_reports VALUES (?, UNIX_TIMESTAMP()-?, 90, 0, '')",
                UUID.randomUUID().toString(), i < 101 ? 90000 : 100);
        }
        var fleet = reports.read();
        assertTrue(fleet.available());
        assertTrue(fleet.truncated());
        assertEquals(50, fleet.instances().size());
        assertTrue(fleet.instances().stream().allMatch(row -> row.stale() && row.ageSeconds() < 86400));
        when(watcher.status()).thenReturn(new Status(Instant.now(), 0, List.of()));
        reports.publish();
        assertEquals(1, jdbc.queryForObject(
            "SELECT COUNT(*) FROM operation_reports WHERE sampled_at < UNIX_TIMESTAMP()-86400", Integer.class));
    }

    @Test void unknownSignalIsUnavailableRatherThanAnEmptySuccess() {
        jdbc.update("INSERT INTO operation_reports VALUES (?, UNIX_TIMESTAMP(), 90, 0, 'synthetic-marker')", id.toString());
        assertEquals(new ServerReports.Fleet(false, false, List.of(), null), reports.read());
    }

    @Test void countsFreshReportsBeyondTheDisplayLimit() {
        assertEquals(new ServerReports.Coverage(0, 2), reports.read().coverage());
        for (int i = 0; i < 53; i++) {
            jdbc.update("INSERT INTO operation_reports VALUES (?, UNIX_TIMESTAMP()-?, 90, 0, '')",
                UUID.randomUUID().toString(), i < 51 ? 0 : 90);
        }
        var fleet = reports.read();
        assertTrue(fleet.truncated());
        assertEquals(50, fleet.instances().size());
        assertEquals(new ServerReports.Coverage(51, 2), fleet.coverage());
    }

    @Test
    @org.junit.jupiter.api.extension.ExtendWith(org.springframework.boot.test.system.OutputCaptureExtension.class)
    void logsOnlyCoverageTransitions(org.springframework.boot.test.system.CapturedOutput output) {
        reports.checkCoverage();
        reports.checkCoverage();
        for (int i = 0; i < 2; i++) {
            jdbc.update("INSERT INTO operation_reports VALUES (?, UNIX_TIMESTAMP(), 90, 0, '')",
                UUID.randomUUID().toString());
            reports.checkCoverage();
        }
        reports.checkCoverage();
        assertEquals(1, output.getAll().lines().filter(s -> s.contains("BANK_COVERAGE state=LOW")).count());
        assertEquals(1, output.getAll().lines().filter(s -> s.contains("BANK_COVERAGE state=RESTORED")).count());
    }

    @Test void rejectsIntervalsThatWouldFloodOrOutliveTheReportingWindow() {
        assertThrows(IllegalArgumentException.class, () -> new ServerReports(jdbc, watcher, sampler, 1000, -1));
        assertThrows(IllegalArgumentException.class, () -> new ServerReports(jdbc, watcher, sampler, 999, 2));
        assertThrows(IllegalArgumentException.class, () -> new ServerReports(jdbc, watcher, sampler, 3600001, 2));
    }
}
