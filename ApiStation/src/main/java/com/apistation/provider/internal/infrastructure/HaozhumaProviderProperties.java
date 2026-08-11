package com.apistation.provider.internal.infrastructure;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.net.URI;
import java.time.Duration;
import java.util.Locale;

/** Runtime-safe configuration for the Haozhuma verification-code adapter. */
@ConfigurationProperties(prefix = "apistation.provider.haozhuma")
public record HaozhumaProviderProperties(
        Boolean enabled,
        URI baseUri,
        Duration connectTimeout,
        Duration requestTimeout,
        Integer maxResponseBytes,
        Duration allocationTtl,
        String currency,
        Duration retryAfter) {

    static final URI HAOZHUMA_BASE_URI = URI.create("https://api.haozhuma.com/sms/");
    static final URI HAOZHUYUN_BASE_URI = URI.create("https://api.haozhuyun.com/sms/");

    private static final Duration DEFAULT_CONNECT_TIMEOUT = Duration.ofSeconds(3);
    private static final Duration DEFAULT_REQUEST_TIMEOUT = Duration.ofSeconds(8);
    private static final int DEFAULT_MAX_RESPONSE_BYTES = 64 * 1024;
    private static final Duration DEFAULT_RETRY_AFTER = Duration.ofSeconds(5);

    public HaozhumaProviderProperties {
        enabled = Boolean.TRUE.equals(enabled);
        baseUri = baseUri == null ? HAOZHUMA_BASE_URI : validateBaseUri(baseUri, false);
        connectTimeout = defaultDuration(connectTimeout, DEFAULT_CONNECT_TIMEOUT);
        requestTimeout = defaultDuration(requestTimeout, DEFAULT_REQUEST_TIMEOUT);
        maxResponseBytes = maxResponseBytes == null ? DEFAULT_MAX_RESPONSE_BYTES : maxResponseBytes;
        allocationTtl = allocationTtl == null ? Duration.ofMinutes(20) : allocationTtl;
        retryAfter = defaultDuration(retryAfter, DEFAULT_RETRY_AFTER);
        currency = normalizeCurrency(currency);

        requireRange(connectTimeout, Duration.ofMillis(100), Duration.ofSeconds(30), "Haozhuma connectTimeout");
        requireRange(requestTimeout, Duration.ofMillis(100), Duration.ofSeconds(60), "Haozhuma requestTimeout");
        requireRange(retryAfter, Duration.ofSeconds(1), Duration.ofMinutes(1), "Haozhuma retryAfter");
        if (maxResponseBytes < 1024 || maxResponseBytes > 1024 * 1024) {
            throw new IllegalArgumentException("Haozhuma maxResponseBytes must be between 1024 and 1048576");
        }
        if (enabled) {
            requireRange(allocationTtl, Duration.ofMinutes(1), Duration.ofHours(24), "Haozhuma allocationTtl");
            if (currency == null) {
                throw new IllegalArgumentException("Haozhuma currency must be configured when enabled");
            }
        }
    }

    private static Duration defaultDuration(Duration value, Duration fallback) {
        return value == null ? fallback : value;
    }

    private static void requireRange(Duration value, Duration minimum, Duration maximum, String field) {
        if (value == null || value.compareTo(minimum) < 0 || value.compareTo(maximum) > 0) {
            throw new IllegalArgumentException(field + " is outside the safe range");
        }
    }

    static URI validateBaseUri(URI value, boolean testBaseAllowed) {
        if (value == null || value.getRawQuery() != null || value.getRawFragment() != null
                || !value.getPath().endsWith("/sms/")) {
            throw new IllegalArgumentException("Haozhuma base URI must point to /sms/ without query or fragment");
        }
        if (!testBaseAllowed) {
            if (!HAOZHUMA_BASE_URI.equals(value) && !HAOZHUYUN_BASE_URI.equals(value)) {
                throw new IllegalArgumentException("Haozhuma production base URI is not allowlisted");
            }
            return value;
        }
        String host = value.getHost();
        boolean loopback = "127.0.0.1".equals(host) || "localhost".equalsIgnoreCase(host)
                || "::1".equals(host) || "0:0:0:0:0:0:0:1".equals(host);
        if (!loopback || !"http".equalsIgnoreCase(value.getScheme())) {
            throw new IllegalArgumentException("Haozhuma test base URI must be loopback HTTP");
        }
        return value;
    }

    private static String normalizeCurrency(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String normalized = value.strip().toUpperCase(Locale.ROOT);
        if (!normalized.matches("[A-Z]{3}")) {
            throw new IllegalArgumentException("Haozhuma currency must be a three-letter code");
        }
        return normalized;
    }

    @Override
    public String toString() {
        return "HaozhumaProviderProperties[enabled=" + enabled
                + ", baseUri=" + baseUri
                + ", connectTimeout=" + connectTimeout
                + ", requestTimeout=" + requestTimeout
                + ", maxResponseBytes=" + maxResponseBytes
                + ", allocationTtl=" + allocationTtl
                + ", currency=" + currency
                + ", retryAfter=" + retryAfter + "]";
    }
}
