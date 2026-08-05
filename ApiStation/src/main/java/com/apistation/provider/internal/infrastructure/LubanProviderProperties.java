package com.apistation.provider.internal.infrastructure;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;
import java.util.Locale;

@ConfigurationProperties(prefix = "apistation.provider.luban")
public record LubanProviderProperties(
        Boolean enabled,
        Duration connectTimeout,
        Duration requestTimeout,
        Integer maxResponseBytes,
        Integer catalogMaxPages,
        Duration allocationTtl,
        String currency,
        Duration retryAfter) {

    private static final Duration DEFAULT_CONNECT_TIMEOUT = Duration.ofSeconds(3);
    private static final Duration DEFAULT_REQUEST_TIMEOUT = Duration.ofSeconds(8);
    private static final int DEFAULT_MAX_RESPONSE_BYTES = 64 * 1024;
    private static final Duration DEFAULT_RETRY_AFTER = Duration.ofSeconds(5);

    public LubanProviderProperties {
        enabled = Boolean.TRUE.equals(enabled);
        connectTimeout = defaultDuration(connectTimeout, DEFAULT_CONNECT_TIMEOUT);
        requestTimeout = defaultDuration(requestTimeout, DEFAULT_REQUEST_TIMEOUT);
        maxResponseBytes = maxResponseBytes == null ? DEFAULT_MAX_RESPONSE_BYTES : maxResponseBytes;
        catalogMaxPages = catalogMaxPages == null ? 20 : catalogMaxPages;
        retryAfter = defaultDuration(retryAfter, DEFAULT_RETRY_AFTER);
        currency = normalizeCurrency(currency);

        requireRange(connectTimeout, Duration.ofMillis(100), Duration.ofSeconds(30));
        requireRange(requestTimeout, Duration.ofMillis(100), Duration.ofSeconds(60));
        requireRange(retryAfter, Duration.ofSeconds(1), Duration.ofMinutes(1));
        if (maxResponseBytes < 1024 || maxResponseBytes > 1024 * 1024) {
            throw new IllegalArgumentException("Luban maxResponseBytes must be between 1024 and 1048576");
        }
        if (catalogMaxPages < 1 || catalogMaxPages > 100) {
            throw new IllegalArgumentException("Luban catalogMaxPages must be between 1 and 100");
        }
        if (enabled) {
            requireRange(allocationTtl, Duration.ofMinutes(1), Duration.ofHours(24));
            if (currency == null) {
                throw new IllegalArgumentException("Luban currency must be configured when enabled");
            }
        }
    }

    private static Duration defaultDuration(Duration value, Duration fallback) {
        return value == null ? fallback : value;
    }

    private static void requireRange(Duration value, Duration minimum, Duration maximum) {
        if (value == null || value.compareTo(minimum) < 0 || value.compareTo(maximum) > 0) {
            throw new IllegalArgumentException("Luban duration configuration is outside the safe range");
        }
    }

    private static String normalizeCurrency(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String normalized = value.strip().toUpperCase(Locale.ROOT);
        if (!normalized.matches("[A-Z]{3}")) {
            throw new IllegalArgumentException("Luban currency must be a three-letter code");
        }
        return normalized;
    }

    @Override
    public String toString() {
        return "LubanProviderProperties[enabled=" + enabled
                + ", connectTimeout=" + connectTimeout
                + ", requestTimeout=" + requestTimeout
                + ", maxResponseBytes=" + maxResponseBytes
                + ", catalogMaxPages=" + catalogMaxPages
                + ", allocationTtl=" + allocationTtl
                + ", currency=" + currency
                + ", retryAfter=" + retryAfter + "]";
    }
}
