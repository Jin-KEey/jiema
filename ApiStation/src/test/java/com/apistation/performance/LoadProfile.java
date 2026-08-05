package com.apistation.performance;

import java.time.Duration;

public record LoadProfile(
        String scenario,
        int warmupOperations,
        int operations,
        int concurrency,
        double minimumThroughputPerSecond,
        Duration maximumP95,
        Duration maximumP99,
        double maximumErrorRate) {

    public LoadProfile {
        if (scenario == null || !scenario.matches("[a-z][a-z0-9-]{0,63}")) {
            throw new IllegalArgumentException("load scenario must be a stable low-cardinality code");
        }
        if (warmupOperations < 0 || operations < 1 || concurrency < 1 || concurrency > operations
                || minimumThroughputPerSecond <= 0
                || maximumP95 == null || maximumP95.isZero() || maximumP95.isNegative()
                || maximumP99 == null || maximumP99.isZero() || maximumP99.isNegative()
                || maximumP99.compareTo(maximumP95) < 0
                || maximumErrorRate < 0 || maximumErrorRate > 1) {
            throw new IllegalArgumentException("load profile is invalid");
        }
    }
}
