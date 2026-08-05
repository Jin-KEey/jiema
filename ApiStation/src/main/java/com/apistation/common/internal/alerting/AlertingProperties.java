package com.apistation.common.internal.alerting;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

@ConfigurationProperties(prefix = "apistation.alerting")
public record AlertingProperties(
        Boolean enabled,
        Duration initialDelay,
        Duration fixedDelay,
        Policy providerConsecutiveFailures,
        Policy mysqlUnavailable,
        Policy redisUnavailable,
        Policy trafficProtectionUnavailable,
        Policy orderFundsAnomaly,
        Policy batchJobFailure,
        Policy trafficRejectionSurge) {

    private static final Duration MAX_DURATION = Duration.ofDays(7);

    public AlertingProperties {
        enabled = Boolean.TRUE.equals(enabled);
        initialDelay = initialDelay == null ? Duration.ofSeconds(30) : initialDelay;
        fixedDelay = fixedDelay == null ? Duration.ofSeconds(30) : fixedDelay;
        providerConsecutiveFailures = policy(
                providerConsecutiveFailures, 3, Duration.ofMinutes(2),
                Duration.ofMinutes(2), Duration.ofMinutes(10));
        mysqlUnavailable = policy(
                mysqlUnavailable, 2, Duration.ofMinutes(1),
                Duration.ofMinutes(1), Duration.ofMinutes(5));
        redisUnavailable = policy(
                redisUnavailable, 2, Duration.ofMinutes(1),
                Duration.ofMinutes(1), Duration.ofMinutes(5));
        trafficProtectionUnavailable = policy(
                trafficProtectionUnavailable, 3, Duration.ofMinutes(2),
                Duration.ofMinutes(2), Duration.ofMinutes(10));
        orderFundsAnomaly = policy(
                orderFundsAnomaly, 2, Duration.ofMinutes(5),
                Duration.ofMinutes(5), Duration.ofMinutes(15));
        batchJobFailure = policy(
                batchJobFailure, 1, Duration.ofMinutes(5),
                Duration.ofMinutes(5), Duration.ofMinutes(15));
        trafficRejectionSurge = policy(
                trafficRejectionSurge, 100, Duration.ofMinutes(5),
                Duration.ofMinutes(5), Duration.ofMinutes(15));

        if (initialDelay.isNegative() || initialDelay.compareTo(Duration.ofDays(1)) > 0) {
            throw new IllegalArgumentException("initialDelay must be between 0 and 1 day");
        }
        if (fixedDelay.isZero() || fixedDelay.isNegative()
                || fixedDelay.compareTo(Duration.ofHours(1)) > 0) {
            throw new IllegalArgumentException("fixedDelay must be greater than 0 and at most 1 hour");
        }
        validateSamplingWindow(fixedDelay, providerConsecutiveFailures, "providerConsecutiveFailures");
        validateSamplingWindow(fixedDelay, mysqlUnavailable, "mysqlUnavailable");
        validateSamplingWindow(fixedDelay, redisUnavailable, "redisUnavailable");
        validateSamplingWindow(fixedDelay, trafficProtectionUnavailable, "trafficProtectionUnavailable");
        validateSamplingWindow(fixedDelay, orderFundsAnomaly, "orderFundsAnomaly");
        validateSamplingWindow(fixedDelay, batchJobFailure, "batchJobFailure");
        validateSamplingWindow(fixedDelay, trafficRejectionSurge, "trafficRejectionSurge");
    }

    private static Policy policy(
            Policy value,
            long threshold,
            Duration window,
            Duration recoveryWindow,
            Duration cooldown) {
        return value == null
                ? new Policy(threshold, window, recoveryWindow, cooldown).validated()
                : value.withDefaults(threshold, window, recoveryWindow, cooldown);
    }

    private static void validateSamplingWindow(
            Duration fixedDelay, Policy policy, String name) {
        if (fixedDelay.compareTo(policy.window()) > 0) {
            throw new IllegalArgumentException(name + ".window must not be shorter than fixedDelay");
        }
    }

    public record Policy(
            Long threshold,
            Duration window,
            Duration recoveryWindow,
            Duration cooldown) {

        private Policy withDefaults(
                long defaultThreshold,
                Duration defaultWindow,
                Duration defaultRecoveryWindow,
                Duration defaultCooldown) {
            return new Policy(
                    threshold == null ? defaultThreshold : threshold,
                    window == null ? defaultWindow : window,
                    recoveryWindow == null ? defaultRecoveryWindow : recoveryWindow,
                    cooldown == null ? defaultCooldown : cooldown).validated();
        }

        private Policy validated() {
            if (threshold == null || threshold <= 0 || threshold > 1_000_000) {
                throw new IllegalArgumentException("alert threshold must be between 1 and 1000000");
            }
            validateDuration(window, "window");
            validateDuration(recoveryWindow, "recoveryWindow");
            validateDuration(cooldown, "cooldown");
            return this;
        }

        private static void validateDuration(Duration value, String name) {
            if (value == null || value.isZero() || value.isNegative()
                    || value.compareTo(MAX_DURATION) > 0) {
                throw new IllegalArgumentException(name + " must be greater than 0 and at most 7 days");
            }
        }
    }
}
