package com.apistation.common.internal.alerting;

import com.apistation.common.api.alerting.AlertCode;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Timer;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.boot.health.registry.HealthContributorRegistry;
import org.springframework.boot.health.registry.ReactiveHealthContributorRegistry;

import java.time.Duration;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class MicrometerAlertSignalSamplerTests {

    @Test
    void samplesHealthAndExistingBusinessMetricsWithoutParsingLogs() {
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        HealthContributorRegistry healthRegistry = mock(HealthContributorRegistry.class);
        ReactiveHealthContributorRegistry reactiveHealthRegistry =
                mock(ReactiveHealthContributorRegistry.class);
        when(healthRegistry.getContributor("db"))
                .thenReturn((HealthIndicator) () -> Health.up().build());
        when(healthRegistry.getContributor("redis"))
                .thenReturn((HealthIndicator) () -> Health.down().build());
        MicrometerAlertSignalSampler sampler = new MicrometerAlertSignalSampler(
                registry, healthRegistry, reactiveHealthRegistry);

        Map<AlertCode, AlertSignalReading> baseline = sampler.sample();
        assertEquals(new AlertSignalReading(0, 1), baseline.get(AlertCode.MYSQL_UNAVAILABLE));
        assertEquals(new AlertSignalReading(1, 0), baseline.get(AlertCode.REDIS_UNAVAILABLE));
        assertEquals(new AlertSignalReading(0, 0),
                baseline.get(AlertCode.PROVIDER_CONSECUTIVE_FAILURES));

        timer(registry, "apistation.provider.call", "outcome", "TIMEOUT", 2);
        counter(registry, "apistation.risk.unavailable", null, null, 3);
        timer(registry, "apistation.openapi.requests", "code",
                "OPENAPI_RATE_LIMIT_UNAVAILABLE", 1);
        counter(registry, "apistation.order.terminal", "status", "FAILED", 1);
        counter(registry, "apistation.order.funds", "outcome", "FAILED", 1);
        counter(registry, "apistation.jobs.items", "outcome", "FAILED", 2);
        counter(registry, "apistation.jobs.items", "outcome", "ERROR", 1);
        counter(registry, "apistation.risk.rejections", "type", "RATE_LIMIT", 50);
        timer(registry, "apistation.openapi.requests", "code",
                "OPENAPI_RATE_LIMIT_EXCEEDED", 50);

        Map<AlertCode, AlertSignalReading> readings = sampler.sample();
        assertEquals(new AlertSignalReading(2, 0),
                readings.get(AlertCode.PROVIDER_CONSECUTIVE_FAILURES));
        assertEquals(new AlertSignalReading(4, 0),
                readings.get(AlertCode.TRAFFIC_PROTECTION_UNAVAILABLE));
        assertEquals(new AlertSignalReading(2, 0),
                readings.get(AlertCode.ORDER_FUNDS_ANOMALY));
        assertEquals(new AlertSignalReading(3, 0),
                readings.get(AlertCode.BATCH_JOB_FAILURE));
        assertEquals(new AlertSignalReading(100, 0),
                readings.get(AlertCode.TRAFFIC_REJECTION_SURGE));

        timer(registry, "apistation.provider.call", "outcome", "SUCCESS", 1);
        assertEquals(new AlertSignalReading(0, 1),
                sampler.sample().get(AlertCode.PROVIDER_CONSECUTIVE_FAILURES));
    }

    @Test
    void healthContributorFailureIsAnUnavailableSignalAndNeverEscapesSampling() {
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        HealthContributorRegistry healthRegistry = mock(HealthContributorRegistry.class);
        when(healthRegistry.getContributor("db"))
                .thenReturn((HealthIndicator) () -> {
                    throw new IllegalStateException("simulated health failure");
                });
        MicrometerAlertSignalSampler sampler = new MicrometerAlertSignalSampler(
                registry, healthRegistry, null);

        Map<AlertCode, AlertSignalReading> readings = sampler.sample();

        assertEquals(new AlertSignalReading(1, 0), readings.get(AlertCode.MYSQL_UNAVAILABLE));
        assertEquals(new AlertSignalReading(1, 0), readings.get(AlertCode.REDIS_UNAVAILABLE));
    }

    private static void counter(
            SimpleMeterRegistry registry,
            String name,
            String tag,
            String value,
            long count) {
        Counter.Builder builder = Counter.builder(name);
        if (tag != null) {
            builder.tags(tag, value);
        }
        builder.register(registry).increment(count);
    }

    private static void timer(
            SimpleMeterRegistry registry,
            String name,
            String tag,
            String value,
            int count) {
        Timer timer = Timer.builder(name).tags(tag, value).register(registry);
        for (int index = 0; index < count; index++) {
            timer.record(Duration.ofMillis(1));
        }
    }
}
