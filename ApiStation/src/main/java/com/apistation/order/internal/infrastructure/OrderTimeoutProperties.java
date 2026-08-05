package com.apistation.order.internal.infrastructure;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

@ConfigurationProperties(prefix = "apistation.order.timeout")
public record OrderTimeoutProperties(
        Boolean enabled,
        Duration initialDelay,
        Duration fixedDelay,
        Integer batchSize,
        Integer maxPerRun) {

    public OrderTimeoutProperties {
        enabled = enabled == null ? Boolean.TRUE : enabled;
        initialDelay = initialDelay == null ? Duration.ofSeconds(10) : initialDelay;
        fixedDelay = fixedDelay == null ? Duration.ofSeconds(30) : fixedDelay;
        batchSize = batchSize == null ? 50 : batchSize;
        maxPerRun = maxPerRun == null ? 500 : maxPerRun;

        if (initialDelay.isNegative() || initialDelay.compareTo(Duration.ofDays(1)) > 0) {
            throw new IllegalArgumentException("initialDelay must be between 0 and 1 day");
        }
        if (fixedDelay.isZero() || fixedDelay.isNegative()
                || fixedDelay.compareTo(Duration.ofDays(1)) > 0) {
            throw new IllegalArgumentException("fixedDelay must be greater than 0 and at most 1 day");
        }
        if (batchSize <= 0 || batchSize > 500) {
            throw new IllegalArgumentException("batchSize must be between 1 and 500");
        }
        if (maxPerRun <= 0 || maxPerRun > 10_000) {
            throw new IllegalArgumentException("maxPerRun must be between 1 and 10000");
        }
    }
}
