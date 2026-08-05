package com.apistation.common.internal.observability;

import com.apistation.common.api.observability.OperationalMetrics;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Locale;
import java.util.Set;

@Component
final class MicrometerOperationalMetrics implements OperationalMetrics {

    private static final Set<String> ORDER_CHANNELS = Set.of("WEBSITE", "OPENAPI");
    private static final Set<String> COMMON_OUTCOMES = Set.of(
            "SUCCESS", "CREATED", "REPLAYED", "REJECTED", "FAILED",
            "UNAVAILABLE", "SKIPPED", "COMPLETED", "WAITING", "TERMINAL");
    private static final Set<String> ORDER_STATUSES = Set.of(
            "COMPLETED", "CANCELLED", "EXPIRED", "FAILED", "REFUNDED");
    private static final Set<String> TERMINAL_TRIGGERS = Set.of(
            "MESSAGE", "USER", "TIMEOUT", "PROVIDER", "FUNDS");
    private static final Set<String> FUND_OPERATIONS = Set.of("DEBIT", "UNFREEZE", "REFUND");
    private static final Set<String> PROVIDER_OPERATIONS = Set.of(
            "ACQUIRE_NUMBER", "QUERY_ALLOCATION", "PULL_MESSAGES", "CANCEL_ALLOCATION",
            "GET_BALANCE");
    private static final Set<String> RISK_TYPES = Set.of("RATE_LIMIT", "BLACKLIST");
    private static final Set<String> JOBS = Set.of(
            "ORDER_TIMEOUT", "SMS_ORDER_FLOW", "PROVIDER_RELEASE");

    private final MeterRegistry registry;

    MicrometerOperationalMetrics(MeterRegistry registry) {
        this.registry = registry;
    }

    @Override
    public void recordOrderCreation(
            String channel, String outcome, String reason, Duration duration) {
        safely(() -> timer("apistation.order.creation", duration,
                "channel", allowed(channel, ORDER_CHANNELS),
                "outcome", allowed(outcome, COMMON_OUTCOMES),
                "reason", stableCode(reason)));
    }

    @Override
    public void recordOrderTerminal(String status, String trigger) {
        safely(() -> counter("apistation.order.terminal",
                "status", allowed(status, ORDER_STATUSES),
                "trigger", allowed(trigger, TERMINAL_TRIGGERS)).increment());
    }

    @Override
    public void recordOrderFunds(String operation, String outcome) {
        safely(() -> counter("apistation.order.funds",
                "operation", allowed(operation, FUND_OPERATIONS),
                "outcome", allowed(outcome, COMMON_OUTCOMES)).increment());
    }

    @Override
    public void recordProviderCall(
            String provider, String operation, String outcome, Duration duration) {
        safely(() -> timer("apistation.provider.call", duration,
                "provider", stableCode(provider),
                "operation", allowed(operation, PROVIDER_OPERATIONS),
                "outcome", stableCode(outcome)));
    }

    @Override
    public void recordNumberAllocation(
            String provider, String outcome, Duration duration) {
        safely(() -> timer("apistation.order.number.allocation", duration,
                "provider", stableCode(provider),
                "outcome", allowed(outcome, COMMON_OUTCOMES)));
    }

    @Override
    public void recordMessageArrival(
            String provider, String outcome, Duration duration) {
        safely(() -> timer("apistation.order.message.arrival", duration,
                "provider", stableCode(provider),
                "outcome", allowed(outcome, COMMON_OUTCOMES)));
    }

    @Override
    public void recordRiskRejection(String type) {
        safely(() -> counter("apistation.risk.rejections",
                "type", allowed(type, RISK_TYPES)).increment());
    }

    @Override
    public void recordRiskUnavailable() {
        safely(() -> counter("apistation.risk.unavailable").increment());
    }

    @Override
    public void recordOpenApiRequest(String outcome, String code, Duration duration) {
        safely(() -> timer("apistation.openapi.requests", duration,
                "outcome", allowed(outcome, COMMON_OUTCOMES),
                "code", stableCode(code)));
    }

    @Override
    public void recordJobItems(String job, String outcome, long count) {
        if (count <= 0) {
            return;
        }
        safely(() -> counter("apistation.jobs.items",
                "job", allowed(job, JOBS),
                "outcome", stableCode(outcome)).increment(count));
    }

    private void timer(String name, Duration duration, String... tags) {
        Timer.builder(name).tags(tags).register(registry).record(nonNegative(duration));
    }

    private Counter counter(String name, String... tags) {
        return Counter.builder(name).tags(tags).register(registry);
    }

    private static void safely(Runnable action) {
        try {
            action.run();
        } catch (RuntimeException ignored) {
            // Metrics are diagnostic only and must never change a business result.
        }
    }

    private static Duration nonNegative(Duration value) {
        return value == null || value.isNegative() ? Duration.ZERO : value;
    }

    private static String allowed(String value, Set<String> allowed) {
        String normalized = normalize(value);
        return allowed.contains(normalized) ? normalized : "UNKNOWN";
    }

    private static String stableCode(String value) {
        String normalized = normalize(value);
        return normalized.matches("[A-Z][A-Z0-9_-]{0,63}") ? normalized : "UNKNOWN";
    }

    private static String normalize(String value) {
        return value == null ? "UNKNOWN" : value.strip().toUpperCase(Locale.ROOT);
    }
}
