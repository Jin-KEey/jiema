package com.apistation.common.internal.alerting;

import com.apistation.common.api.alerting.AlertCode;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Meter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthContributor;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.boot.health.contributor.ReactiveHealthContributor;
import org.springframework.boot.health.contributor.Status;
import org.springframework.boot.health.registry.HealthContributorRegistry;
import org.springframework.boot.health.registry.ReactiveHealthContributorRegistry;

import java.util.EnumMap;
import java.util.Map;
import java.util.Set;

final class MicrometerAlertSignalSampler implements AlertSignalSampler {

    private static final Set<String> OPENAPI_UNAVAILABLE_CODES = Set.of(
            "OPENAPI_API_AUTHENTICATION_UNAVAILABLE",
            "OPENAPI_API_RATE_LIMIT_UNAVAILABLE",
            "OPENAPI_AUTHENTICATION_UNAVAILABLE",
            "OPENAPI_RATE_LIMIT_UNAVAILABLE",
            "RISK_CONTROL_UNAVAILABLE");

    private final MeterRegistry meterRegistry;
    private final HealthContributorRegistry healthRegistry;
    private final ReactiveHealthContributorRegistry reactiveHealthRegistry;
    private final EnumMap<AlertCode, Totals> previousTotals = new EnumMap<>(AlertCode.class);

    MicrometerAlertSignalSampler(
            MeterRegistry meterRegistry,
            HealthContributorRegistry healthRegistry,
            ReactiveHealthContributorRegistry reactiveHealthRegistry) {
        this.meterRegistry = meterRegistry;
        this.healthRegistry = healthRegistry;
        this.reactiveHealthRegistry = reactiveHealthRegistry;
    }

    @Override
    public synchronized Map<AlertCode, AlertSignalReading> sample() {
        EnumMap<AlertCode, AlertSignalReading> readings = new EnumMap<>(AlertCode.class);
        readings.put(AlertCode.PROVIDER_CONSECUTIVE_FAILURES, delta(
                AlertCode.PROVIDER_CONSECUTIVE_FAILURES, providerTotals()));
        readings.put(AlertCode.MYSQL_UNAVAILABLE, health("db"));
        readings.put(AlertCode.REDIS_UNAVAILABLE, health("redis"));
        readings.put(AlertCode.TRAFFIC_PROTECTION_UNAVAILABLE, delta(
                AlertCode.TRAFFIC_PROTECTION_UNAVAILABLE, protectionUnavailableTotals()));
        readings.put(AlertCode.ORDER_FUNDS_ANOMALY, delta(
                AlertCode.ORDER_FUNDS_ANOMALY, orderFundsTotals()));
        readings.put(AlertCode.BATCH_JOB_FAILURE, delta(
                AlertCode.BATCH_JOB_FAILURE, batchFailureTotals()));
        readings.put(AlertCode.TRAFFIC_REJECTION_SURGE, delta(
                AlertCode.TRAFFIC_REJECTION_SURGE, trafficRejectionTotals()));
        return Map.copyOf(readings);
    }

    private Totals providerTotals() {
        long failures = 0;
        long successes = 0;
        for (Meter meter : meterRegistry.getMeters()) {
            if (!"apistation.provider.call".equals(meter.getId().getName())
                    || !(meter instanceof Timer timer)) {
                continue;
            }
            String outcome = meter.getId().getTag("outcome");
            if ("SUCCESS".equals(outcome)) {
                successes += timer.count();
            } else if (outcome != null) {
                failures += timer.count();
            }
        }
        return new Totals(failures, successes);
    }

    private Totals protectionUnavailableTotals() {
        long failures = counterTotal("apistation.risk.unavailable", null, null)
                + timerTotal("apistation.openapi.requests", "code", OPENAPI_UNAVAILABLE_CODES);
        return new Totals(failures, 0);
    }

    private Totals orderFundsTotals() {
        long failures = counterTotal("apistation.order.terminal", "status", "FAILED")
                + counterTotal("apistation.order.funds", "outcome", "FAILED");
        return new Totals(failures, 0);
    }

    private Totals batchFailureTotals() {
        long failures = counterTotal("apistation.jobs.items", "outcome", "FAILED")
                + counterTotal("apistation.jobs.items", "outcome", "ERROR");
        return new Totals(failures, 0);
    }

    private Totals trafficRejectionTotals() {
        long failures = counterTotal("apistation.risk.rejections", null, null)
                + timerTotal(
                "apistation.openapi.requests", "code", Set.of("OPENAPI_RATE_LIMIT_EXCEEDED"));
        return new Totals(failures, 0);
    }

    private long counterTotal(String name, String tag, String value) {
        long total = 0;
        for (Meter meter : meterRegistry.getMeters()) {
            if (!name.equals(meter.getId().getName()) || !(meter instanceof Counter counter)) {
                continue;
            }
            if (tag == null || value.equals(meter.getId().getTag(tag))) {
                total += integral(counter.count());
            }
        }
        return total;
    }

    private long timerTotal(String name, String tag, Set<String> values) {
        long total = 0;
        for (Meter meter : meterRegistry.getMeters()) {
            if (!name.equals(meter.getId().getName()) || !(meter instanceof Timer timer)) {
                continue;
            }
            if (values.contains(meter.getId().getTag(tag))) {
                total += timer.count();
            }
        }
        return total;
    }

    private AlertSignalReading health(String contributorName) {
        try {
            HealthContributor contributor = healthRegistry == null
                    ? null : healthRegistry.getContributor(contributorName);
            if (contributor == null && reactiveHealthRegistry != null) {
                ReactiveHealthContributor reactive = reactiveHealthRegistry
                        .getContributor(contributorName);
                contributor = reactive == null ? null : reactive.asHealthContributor();
            }
            if (!(contributor instanceof HealthIndicator indicator)) {
                return AlertSignalReading.unhealthy(1);
            }
            Health health = indicator.health();
            return Status.UP.equals(health.getStatus())
                    ? AlertSignalReading.healthySample()
                    : AlertSignalReading.unhealthy(1);
        } catch (RuntimeException exception) {
            return AlertSignalReading.unhealthy(1);
        }
    }

    private AlertSignalReading delta(AlertCode code, Totals current) {
        Totals previous = previousTotals.put(code, current);
        if (previous == null) {
            return new AlertSignalReading(0, 0);
        }
        return new AlertSignalReading(
                nonNegativeDelta(current.unhealthy(), previous.unhealthy()),
                nonNegativeDelta(current.healthy(), previous.healthy()));
    }

    private static long nonNegativeDelta(long current, long previous) {
        return current >= previous ? current - previous : 0;
    }

    private static long integral(double value) {
        if (!Double.isFinite(value) || value <= 0) {
            return 0;
        }
        return value >= Long.MAX_VALUE ? Long.MAX_VALUE : Math.round(value);
    }

    private record Totals(long unhealthy, long healthy) {
    }
}
