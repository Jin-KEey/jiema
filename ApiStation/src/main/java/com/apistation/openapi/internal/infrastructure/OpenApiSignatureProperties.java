package com.apistation.openapi.internal.infrastructure;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

@ConfigurationProperties(prefix = "apistation.openapi.signature")
public record OpenApiSignatureProperties(
        Boolean enabled,
        Duration allowedClockSkew,
        Duration nonceRetention,
        Integer maxBodyBytes,
        Integer cleanupBatchSize) {

    public OpenApiSignatureProperties {
        enabled = Boolean.TRUE.equals(enabled);
        allowedClockSkew = allowedClockSkew == null ? Duration.ofMinutes(5) : allowedClockSkew;
        nonceRetention = nonceRetention == null ? Duration.ofMinutes(15) : nonceRetention;
        maxBodyBytes = maxBodyBytes == null ? 1_048_576 : maxBodyBytes;
        cleanupBatchSize = cleanupBatchSize == null ? 1_000 : cleanupBatchSize;
        if (allowedClockSkew.isZero() || allowedClockSkew.isNegative()
                || allowedClockSkew.compareTo(Duration.ofMinutes(30)) > 0
                || nonceRetention.compareTo(allowedClockSkew.multipliedBy(2)) < 0
                || nonceRetention.compareTo(Duration.ofDays(1)) > 0
                || maxBodyBytes < 1 || maxBodyBytes > 10 * 1_048_576
                || cleanupBatchSize < 1 || cleanupBatchSize > 10_000) {
            throw new IllegalArgumentException("Open API signature configuration is invalid");
        }
    }
}
