package com.apistation.common.internal.alerting;

import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class AlertingPropertiesTests {

    @Test
    void defaultsMakeEveryThresholdWindowRecoveryAndCooldownExplicit() {
        AlertingProperties properties = new AlertingProperties(
                true, null, null, null, null, null, null, null, null, null);

        assertEquals(Duration.ofSeconds(30), properties.fixedDelay());
        assertPolicy(properties.providerConsecutiveFailures(), 3, 2, 2, 10);
        assertPolicy(properties.mysqlUnavailable(), 2, 1, 1, 5);
        assertPolicy(properties.redisUnavailable(), 2, 1, 1, 5);
        assertPolicy(properties.trafficProtectionUnavailable(), 3, 2, 2, 10);
        assertPolicy(properties.orderFundsAnomaly(), 2, 5, 5, 15);
        assertPolicy(properties.batchJobFailure(), 1, 5, 5, 15);
        assertPolicy(properties.trafficRejectionSurge(), 100, 5, 5, 15);
    }

    @Test
    void invalidThresholdAndSamplingWindowFailClosed() {
        AlertingProperties.Policy invalidThreshold = new AlertingProperties.Policy(
                0L, Duration.ofMinutes(1), Duration.ofMinutes(1), Duration.ofMinutes(1));
        assertThrows(IllegalArgumentException.class, () -> new AlertingProperties(
                true, Duration.ZERO, Duration.ofSeconds(30), invalidThreshold,
                null, null, null, null, null, null));

        AlertingProperties.Policy shortWindow = new AlertingProperties.Policy(
                1L, Duration.ofSeconds(10), Duration.ofMinutes(1), Duration.ofMinutes(1));
        assertThrows(IllegalArgumentException.class, () -> new AlertingProperties(
                true, Duration.ZERO, Duration.ofSeconds(30), shortWindow,
                null, null, null, null, null, null));
    }

    private static void assertPolicy(
            AlertingProperties.Policy policy,
            long threshold,
            long windowMinutes,
            long recoveryMinutes,
            long cooldownMinutes) {
        assertEquals(threshold, policy.threshold());
        assertEquals(Duration.ofMinutes(windowMinutes), policy.window());
        assertEquals(Duration.ofMinutes(recoveryMinutes), policy.recoveryWindow());
        assertEquals(Duration.ofMinutes(cooldownMinutes), policy.cooldown());
    }
}
