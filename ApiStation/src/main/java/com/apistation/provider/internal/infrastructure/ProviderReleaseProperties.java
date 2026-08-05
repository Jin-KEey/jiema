package com.apistation.provider.internal.infrastructure;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

@ConfigurationProperties(prefix = "apistation.provider.release")
public record ProviderReleaseProperties(
        Boolean enabled,
        Duration initialDelay,
        Duration fixedDelay,
        Integer batchSize) {

    public ProviderReleaseProperties {
        enabled = Boolean.TRUE.equals(enabled);
        initialDelay = initialDelay == null ? Duration.ofSeconds(2) : initialDelay;
        fixedDelay = fixedDelay == null ? Duration.ofSeconds(5) : fixedDelay;
        batchSize = batchSize == null ? 50 : batchSize;
        if (initialDelay.isNegative()) {
            throw new IllegalArgumentException("initialDelay must not be negative");
        }
        if (fixedDelay.isZero() || fixedDelay.isNegative()) {
            throw new IllegalArgumentException("fixedDelay must be positive");
        }
        if (batchSize <= 0 || batchSize > 500) {
            throw new IllegalArgumentException("batchSize must be between 1 and 500");
        }
    }
}
