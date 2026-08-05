package com.apistation.common.internal.alerting;

import com.apistation.common.api.alerting.AlertCode;
import com.apistation.common.api.alerting.AlertNotification;
import com.apistation.common.api.alerting.AlertTransition;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AlertCoordinatorTests {

    @Test
    void allCorePoliciesTriggerOnceRecoverOnceAndDoNotRepeatWhileActive() {
        MutableClock clock = new MutableClock(Instant.parse("2026-08-04T00:00:00Z"));
        AtomicReference<Map<AlertCode, AlertSignalReading>> readings =
                new AtomicReference<>(unhealthyReadings());
        List<AlertNotification> notifications = new ArrayList<>();
        AlertCoordinator coordinator = coordinator(
                readings::get, notifications::add, clock, uniformProperties());

        AlertCoordinator.AlertSampleResult first = coordinator.runOnce();
        AlertCoordinator.AlertSampleResult repeated = coordinator.runOnce();

        assertEquals(AlertCode.values().length, first.triggered());
        assertEquals(0, repeated.triggered());
        assertEquals(AlertCode.values().length, notifications.size());
        assertTrue(notifications.stream().allMatch(
                item -> item.transition() == AlertTransition.TRIGGERED));

        readings.set(healthyReadings());
        clock.advance(Duration.ofSeconds(1));
        assertEquals(0, coordinator.runOnce().recovered());
        clock.advance(Duration.ofSeconds(10));
        AlertCoordinator.AlertSampleResult recovery = coordinator.runOnce();

        assertEquals(AlertCode.values().length, recovery.recovered());
        assertEquals(AlertCode.values().length * 2, notifications.size());
        assertTrue(notifications.stream().skip(AlertCode.values().length)
                .allMatch(item -> item.transition() == AlertTransition.RECOVERED));
    }

    @Test
    void providerUsesConsecutiveFailuresRecoveryWindowAndCooldown() {
        MutableClock clock = new MutableClock(Instant.parse("2026-08-04T00:00:00Z"));
        AtomicReference<Map<AlertCode, AlertSignalReading>> readings = new AtomicReference<>();
        List<AlertNotification> notifications = new ArrayList<>();
        AlertingProperties properties = propertiesWithProviderPolicy(new AlertingProperties.Policy(
                3L, Duration.ofMinutes(2), Duration.ofMinutes(1), Duration.ofMinutes(2)));
        AlertCoordinator coordinator = coordinator(
                readings::get, notifications::add, clock, properties);

        readings.set(Map.of(
                AlertCode.PROVIDER_CONSECUTIVE_FAILURES, new AlertSignalReading(1, 0)));
        assertEquals(0, coordinator.runOnce().triggered());
        readings.set(Map.of(
                AlertCode.PROVIDER_CONSECUTIVE_FAILURES, new AlertSignalReading(2, 0)));
        assertEquals(1, coordinator.runOnce().triggered());
        assertEquals(0, coordinator.runOnce().triggered());

        readings.set(Map.of(
                AlertCode.PROVIDER_CONSECUTIVE_FAILURES, new AlertSignalReading(0, 1)));
        clock.advance(Duration.ofSeconds(1));
        assertEquals(0, coordinator.runOnce().recovered());
        readings.set(Map.of(
                AlertCode.PROVIDER_CONSECUTIVE_FAILURES, new AlertSignalReading(0, 0)));
        clock.advance(Duration.ofMinutes(1));
        assertEquals(1, coordinator.runOnce().recovered());

        readings.set(Map.of(
                AlertCode.PROVIDER_CONSECUTIVE_FAILURES, new AlertSignalReading(3, 0)));
        clock.advance(Duration.ofSeconds(30));
        assertEquals(0, coordinator.runOnce().triggered());
        clock.advance(Duration.ofSeconds(90));
        assertEquals(1, coordinator.runOnce().triggered());

        assertEquals(List.of(
                        AlertTransition.TRIGGERED,
                        AlertTransition.RECOVERED,
                        AlertTransition.TRIGGERED),
                notifications.stream().map(AlertNotification::transition).toList());
    }

    @Test
    void notificationAndSamplingFailuresAreIsolatedWithoutDuplicateTransition() {
        MutableClock clock = new MutableClock(Instant.parse("2026-08-04T00:00:00Z"));
        AtomicInteger sends = new AtomicInteger();
        AlertCoordinator coordinator = coordinator(
                () -> Map.of(AlertCode.BATCH_JOB_FAILURE, AlertSignalReading.unhealthy(1)),
                notification -> {
                    sends.incrementAndGet();
                    throw new IllegalStateException("simulated notifier failure");
                },
                clock,
                uniformProperties());

        AlertCoordinator.AlertSampleResult result = assertDoesNotThrow(coordinator::runOnce);
        assertEquals(1, result.notificationFailures());
        assertDoesNotThrow(coordinator::runOnce);
        assertEquals(1, sends.get());

        AlertCoordinator samplingFailure = coordinator(
                () -> {
                    throw new IllegalStateException("simulated sampling failure");
                },
                notification -> {
                },
                clock,
                uniformProperties());
        AlertCoordinator.AlertSampleResult failed = assertDoesNotThrow(samplingFailure::runOnce);
        assertTrue(failed.samplingFailed());
    }

    @Test
    void concurrentSamplingSkipsSecondRunAndCannotDuplicateAlert() throws Exception {
        MutableClock clock = new MutableClock(Instant.parse("2026-08-04T00:00:00Z"));
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        List<AlertNotification> notifications = new ArrayList<>();
        AlertCoordinator coordinator = coordinator(
                () -> {
                    entered.countDown();
                    try {
                        assertTrue(release.await(5, TimeUnit.SECONDS));
                    } catch (InterruptedException exception) {
                        Thread.currentThread().interrupt();
                        throw new IllegalStateException(exception);
                    }
                    return Map.of(
                            AlertCode.BATCH_JOB_FAILURE, AlertSignalReading.unhealthy(1));
                },
                notifications::add,
                clock,
                uniformProperties());

        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            Future<AlertCoordinator.AlertSampleResult> first = executor.submit(coordinator::runOnce);
            assertTrue(entered.await(5, TimeUnit.SECONDS));
            AlertCoordinator.AlertSampleResult second = coordinator.runOnce();
            assertTrue(second.concurrentSkipped());
            release.countDown();
            assertFalse(first.get(5, TimeUnit.SECONDS).concurrentSkipped());
        }
        assertEquals(1, notifications.size());
    }

    private static AlertCoordinator coordinator(
            AlertSignalSampler sampler,
            com.apistation.common.api.alerting.AlertNotifier notifier,
            MutableClock clock,
            AlertingProperties properties) {
        return new AlertCoordinator(
                sampler,
                notifier,
                new AlertingDiagnostics(new SimpleMeterRegistry()),
                properties,
                clock);
    }

    private static Map<AlertCode, AlertSignalReading> unhealthyReadings() {
        EnumMap<AlertCode, AlertSignalReading> readings = new EnumMap<>(AlertCode.class);
        for (AlertCode code : AlertCode.values()) {
            readings.put(code, AlertSignalReading.unhealthy(1));
        }
        return readings;
    }

    private static Map<AlertCode, AlertSignalReading> healthyReadings() {
        EnumMap<AlertCode, AlertSignalReading> readings = new EnumMap<>(AlertCode.class);
        for (AlertCode code : AlertCode.values()) {
            readings.put(code, new AlertSignalReading(0, 1));
        }
        return readings;
    }

    private static AlertingProperties uniformProperties() {
        AlertingProperties.Policy policy = new AlertingProperties.Policy(
                1L, Duration.ofMinutes(1), Duration.ofSeconds(10), Duration.ofSeconds(10));
        return new AlertingProperties(
                true, Duration.ZERO, Duration.ofSeconds(1),
                policy, policy, policy, policy, policy, policy, policy);
    }

    private static AlertingProperties propertiesWithProviderPolicy(
            AlertingProperties.Policy providerPolicy) {
        AlertingProperties.Policy inactive = new AlertingProperties.Policy(
                1_000_000L, Duration.ofMinutes(10), Duration.ofMinutes(1), Duration.ofMinutes(1));
        return new AlertingProperties(
                true, Duration.ZERO, Duration.ofSeconds(1), providerPolicy,
                inactive, inactive, inactive, inactive, inactive, inactive);
    }
}
