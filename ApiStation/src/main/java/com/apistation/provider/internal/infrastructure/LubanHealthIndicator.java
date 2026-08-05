package com.apistation.provider.internal.infrastructure;

import com.apistation.common.api.observability.OperationalMetrics;
import com.apistation.provider.api.SmsProviderException;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;

final class LubanHealthIndicator implements HealthIndicator {

    private static final Duration CACHE_TTL = Duration.ofSeconds(30);

    private final LubanApiClient client;
    private final OperationalMetrics operationalMetrics;
    private final Clock clock;
    private volatile CachedHealth cachedHealth;

    LubanHealthIndicator(
            LubanApiClient client,
            OperationalMetrics operationalMetrics,
            Clock clock) {
        this.client = Objects.requireNonNull(client, "client must not be null");
        this.operationalMetrics = Objects.requireNonNull(
                operationalMetrics, "operationalMetrics must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    @Override
    public Health health() {
        Instant now = clock.instant();
        CachedHealth current = cachedHealth;
        if (current != null && now.isBefore(current.expiresAt())) {
            return current.health();
        }
        synchronized (this) {
            current = cachedHealth;
            if (current != null && now.isBefore(current.expiresAt())) {
                return current.health();
            }
            Health refreshed = refresh();
            cachedHealth = new CachedHealth(refreshed, now.plus(CACHE_TTL));
            return refreshed;
        }
    }

    private Health refresh() {
        long startedAt = System.nanoTime();
        try {
            requireValidBalance(client.getBalance());
            operationalMetrics.recordProviderCall(
                    LubanApiClient.PROVIDER_CODE,
                    "GET_BALANCE",
                    "SUCCESS",
                    Duration.ofNanos(System.nanoTime() - startedAt));
            return Health.up().withDetail("provider", LubanApiClient.PROVIDER_CODE).build();
        } catch (SmsProviderException | RuntimeException exception) {
            operationalMetrics.recordProviderCall(
                    LubanApiClient.PROVIDER_CODE,
                    "GET_BALANCE",
                    "FAILED",
                    Duration.ofNanos(System.nanoTime() - startedAt));
            return Health.down().withDetail("provider", LubanApiClient.PROVIDER_CODE).build();
        }
    }

    private static void requireValidBalance(JsonNode root) {
        JsonNode code = root == null ? null : root.get("code");
        JsonNode balance = root == null ? null : root.get("balance");
        if (code == null || !code.isIntegralNumber() || !code.canConvertToInt()
                || code.intValue() != 0
                || balance == null || !balance.isTextual()) {
            throw new IllegalArgumentException("invalid Luban health response");
        }
        String value = balance.textValue().strip();
        if (value.isEmpty() || value.length() > 64) {
            throw new IllegalArgumentException("invalid Luban health response");
        }
        try {
            BigDecimal amount = new BigDecimal(value);
            if (amount.signum() < 0 || amount.precision() - amount.scale() > 15) {
                throw new IllegalArgumentException("invalid Luban health response");
            }
        } catch (NumberFormatException exception) {
            throw new IllegalArgumentException("invalid Luban health response");
        }
    }

    private record CachedHealth(Health health, Instant expiresAt) {
    }
}
