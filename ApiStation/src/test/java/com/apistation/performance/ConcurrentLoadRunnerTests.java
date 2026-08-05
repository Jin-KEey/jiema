package com.apistation.performance;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.LockSupport;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ConcurrentLoadRunnerTests {

    @Test
    void rejectsUnstableOrImpossibleProfiles() {
        assertThrows(IllegalArgumentException.class, () -> new LoadProfile(
                "User-42", 0, 10, 2, 1, Duration.ofSeconds(1), Duration.ofSeconds(2), 0));
        assertThrows(IllegalArgumentException.class, () -> new LoadProfile(
                "valid", 0, 2, 3, 1, Duration.ofSeconds(1), Duration.ofSeconds(2), 0));
        assertThrows(IllegalArgumentException.class, () -> new LoadProfile(
                "valid", 0, 2, 2, 1, Duration.ofSeconds(2), Duration.ofSeconds(1), 0));
    }

    @Test
    void runsWarmupOutsideMeasurementAndUsesRequestedConcurrency() throws Exception {
        LoadProfile profile = new LoadProfile(
                "runner-success", 4, 40, 8, 1, Duration.ofSeconds(1), Duration.ofSeconds(2), 0);
        AtomicInteger calls = new AtomicInteger();
        AtomicInteger inFlight = new AtomicInteger();
        AtomicInteger maximumInFlight = new AtomicInteger();

        LoadResult result = ConcurrentLoadRunner.run(profile, index -> {
            calls.incrementAndGet();
            int current = inFlight.incrementAndGet();
            maximumInFlight.accumulateAndGet(current, Math::max);
            LockSupport.parkNanos(Duration.ofMillis(2).toNanos());
            inFlight.decrementAndGet();
        });

        assertEquals(44, calls.get());
        assertEquals(40, result.successes());
        assertEquals(0, result.errors());
        assertTrue(result.processCpuMillis() >= 0);
        assertTrue(result.normalizedProcessCpuPercent() >= 0);
        assertTrue(result.peakHeapUsedBytes() > 0);
        assertTrue(maximumInFlight.get() > 1);
        ConcurrentLoadRunner.assertMeets(profile, result);
    }

    @Test
    void reportsOnlyStableErrorTypesAndFailsErrorBudget() throws Exception {
        LoadProfile profile = new LoadProfile(
                "runner-errors", 0, 10, 2, 1, Duration.ofSeconds(1), Duration.ofSeconds(2), 0);
        LoadResult result = ConcurrentLoadRunner.run(profile, index -> {
            if (index % 2 == 0) {
                throw new IllegalStateException("sensitive value must not enter the report");
            }
        });

        assertEquals(5, result.errors());
        assertEquals(5L, result.errorTypes().get("IllegalStateException"));
        assertTrue(result.safeReport().toString().contains("IllegalStateException"));
        assertTrue(!result.safeReport().toString().contains("sensitive value"));
        assertThrows(AssertionError.class, () -> ConcurrentLoadRunner.assertMeets(profile, result));
    }

    @Test
    void capacityReportRejectsNonWhitelistedSensitiveFields() {
        LoadResult result = new LoadResult(
                "safe-report", 1, 1, 0, 1, 1, 1, 1, 1_000, 0, 1, 1, 1, Map.of());

        assertThrows(IllegalArgumentException.class, () -> CapacityReportWriter.write(
                "p7-006-unit.json",
                "MYSQL",
                Map.of("databaseUrl", "jdbc:mysql://sensitive"),
                List.of(result),
                Map.of("allBalancesNonNegative", true)));
        assertThrows(IllegalArgumentException.class, () -> CapacityReportWriter.write(
                "p7-006-unit.json",
                "MYSQL",
                Map.of("baselineScope", "LOCAL_TEST"),
                List.of(result),
                Map.of("allBalancesNonNegative", false)));
    }
}
