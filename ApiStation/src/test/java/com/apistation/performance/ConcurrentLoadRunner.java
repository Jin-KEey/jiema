package com.apistation.performance;

import java.lang.management.ManagementFactory;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.LongAdder;

import static org.junit.jupiter.api.Assertions.fail;

public final class ConcurrentLoadRunner {

    private static final Duration PHASE_TIMEOUT = Duration.ofMinutes(3);

    private ConcurrentLoadRunner() {
    }

    public static LoadResult run(LoadProfile profile, CheckedOperation operation) throws Exception {
        if (profile.warmupOperations() > 0) {
            PhaseResult warmup = executePhase(
                    profile.warmupOperations(),
                    Math.min(profile.concurrency(), profile.warmupOperations()),
                    0,
                    operation);
            if (warmup.errors() > 0) {
                fail("warmup failed for " + profile.scenario() + " with stable error types " + warmup.errorTypes());
            }
        }

        PhaseResult measured = executePhase(
                profile.operations(),
                profile.concurrency(),
                profile.warmupOperations(),
                operation);
        long[] sorted = measured.latenciesNanos().clone();
        Arrays.sort(sorted);
        double seconds = Math.max(1, measured.durationNanos()) / 1_000_000_000.0;
        int errors = measured.errors();
        int successes = profile.operations() - errors;
        double normalizedCpuPercent = measured.processCpuNanos() <= 0
                ? 0
                : measured.processCpuNanos() * 100.0
                        / measured.durationNanos()
                        / Runtime.getRuntime().availableProcessors();
        return new LoadResult(
                profile.scenario(),
                profile.operations(),
                successes,
                errors,
                Math.max(1, TimeUnit.NANOSECONDS.toMillis(measured.durationNanos())),
                TimeUnit.NANOSECONDS.toMillis(measured.processCpuNanos()),
                normalizedCpuPercent,
                measured.peakHeapUsedBytes(),
                profile.operations() / seconds,
                errors / (double) profile.operations(),
                percentileMillis(sorted, 50),
                percentileMillis(sorted, 95),
                percentileMillis(sorted, 99),
                measured.errorTypes());
    }

    public static void assertMeets(LoadProfile profile, LoadResult result) {
        List<String> violations = new ArrayList<>();
        if (result.throughputPerSecond() < profile.minimumThroughputPerSecond()) {
            violations.add("throughput");
        }
        if (result.p95Millis() > profile.maximumP95().toMillis()) {
            violations.add("p95");
        }
        if (result.p99Millis() > profile.maximumP99().toMillis()) {
            violations.add("p99");
        }
        if (result.errorRate() > profile.maximumErrorRate()) {
            violations.add("errorRate");
        }
        if (!violations.isEmpty()) {
            fail("capacity baseline failed for " + profile.scenario()
                    + " on " + String.join(",", violations)
                    + "; result=" + result.safeReport());
        }
    }

    private static PhaseResult executePhase(
            int operations,
            int concurrency,
            int operationIndexBase,
            CheckedOperation operation) throws Exception {
        AtomicInteger nextOperation = new AtomicInteger();
        AtomicInteger errors = new AtomicInteger();
        long[] latencies = new long[operations];
        ConcurrentHashMap<String, LongAdder> errorTypes = new ConcurrentHashMap<>();
        CountDownLatch ready = new CountDownLatch(concurrency);
        CountDownLatch start = new CountDownLatch(1);
        AtomicLong peakHeapUsedBytes = new AtomicLong(heapUsedBytes());
        try (ExecutorService executor = Executors.newFixedThreadPool(concurrency);
                ScheduledExecutorService resourceSampler = Executors.newSingleThreadScheduledExecutor(runnable ->
                        Thread.ofPlatform().daemon().name("capacity-resource-sampler").unstarted(runnable))) {
            List<Future<?>> futures = new ArrayList<>();
            for (int worker = 0; worker < concurrency; worker++) {
                futures.add(executor.submit(() -> {
                    ready.countDown();
                    start.await();
                    while (true) {
                        int index = nextOperation.getAndIncrement();
                        if (index >= operations) {
                            return null;
                        }
                        long started = System.nanoTime();
                        try {
                            operation.run(operationIndexBase + index);
                        } catch (Throwable throwable) {
                            errors.incrementAndGet();
                            errorTypes.computeIfAbsent(
                                    stableErrorType(throwable), ignored -> new LongAdder()).increment();
                        } finally {
                            latencies[index] = Math.max(1, System.nanoTime() - started);
                        }
                    }
                }));
            }
            if (!ready.await(30, TimeUnit.SECONDS)) {
                fail("load workers did not become ready");
            }
            long cpuStarted = processCpuNanos();
            long started = System.nanoTime();
            resourceSampler.scheduleAtFixedRate(
                    () -> peakHeapUsedBytes.accumulateAndGet(heapUsedBytes(), Math::max),
                    0,
                    10,
                    TimeUnit.MILLISECONDS);
            start.countDown();
            for (Future<?> future : futures) {
                future.get(PHASE_TIMEOUT.toSeconds(), TimeUnit.SECONDS);
            }
            long elapsed = System.nanoTime() - started;
            long cpuElapsed = Math.max(0, processCpuNanos() - cpuStarted);
            peakHeapUsedBytes.accumulateAndGet(heapUsedBytes(), Math::max);
            resourceSampler.shutdownNow();
            Map<String, Long> stableErrors = new TreeMap<>();
            errorTypes.forEach((type, count) -> stableErrors.put(type, count.longValue()));
            return new PhaseResult(
                    latencies,
                    elapsed,
                    cpuElapsed,
                    peakHeapUsedBytes.get(),
                    errors.get(),
                    stableErrors);
        }
    }

    private static long processCpuNanos() {
        if (ManagementFactory.getOperatingSystemMXBean()
                instanceof com.sun.management.OperatingSystemMXBean operatingSystem) {
            return Math.max(0, operatingSystem.getProcessCpuTime());
        }
        return 0;
    }

    private static long heapUsedBytes() {
        return Math.max(0, ManagementFactory.getMemoryMXBean().getHeapMemoryUsage().getUsed());
    }

    private static long percentileMillis(long[] sortedNanos, int percentile) {
        int index = Math.max(0, (int) Math.ceil(percentile / 100.0 * sortedNanos.length) - 1);
        return TimeUnit.NANOSECONDS.toMillis(sortedNanos[index]);
    }

    private static String stableErrorType(Throwable throwable) {
        String name = throwable.getClass().getSimpleName();
        return name.matches("[A-Za-z][A-Za-z0-9]{0,63}") ? name : "UnknownError";
    }

    @FunctionalInterface
    public interface CheckedOperation {
        void run(int operationIndex) throws Exception;
    }

    private record PhaseResult(
            long[] latenciesNanos,
            long durationNanos,
            long processCpuNanos,
            long peakHeapUsedBytes,
            int errors,
            Map<String, Long> errorTypes) {
    }
}
