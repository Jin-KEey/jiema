package com.apistation.performance;

import java.util.LinkedHashMap;
import java.util.Map;

public record LoadResult(
        String scenario,
        int operations,
        int successes,
        int errors,
        long durationMillis,
        long processCpuMillis,
        double normalizedProcessCpuPercent,
        long peakHeapUsedBytes,
        double throughputPerSecond,
        double errorRate,
        long p50Millis,
        long p95Millis,
        long p99Millis,
        Map<String, Long> errorTypes) {

    public LoadResult {
        errorTypes = Map.copyOf(errorTypes);
    }

    public Map<String, Object> safeReport() {
        Map<String, Object> report = new LinkedHashMap<>();
        report.put("scenario", scenario);
        report.put("operations", operations);
        report.put("successes", successes);
        report.put("errors", errors);
        report.put("durationMillis", durationMillis);
        report.put("processCpuMillis", processCpuMillis);
        report.put("normalizedProcessCpuPercent", rounded(normalizedProcessCpuPercent));
        report.put("peakHeapUsedBytes", peakHeapUsedBytes);
        report.put("throughputPerSecond", rounded(throughputPerSecond));
        report.put("errorRate", rounded(errorRate));
        report.put("p50Millis", p50Millis);
        report.put("p95Millis", p95Millis);
        report.put("p99Millis", p99Millis);
        report.put("errorTypes", errorTypes);
        return report;
    }

    private static double rounded(double value) {
        return Math.round(value * 100.0) / 100.0;
    }
}
