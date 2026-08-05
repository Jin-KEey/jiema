package com.apistation.common.internal.alerting;

import com.apistation.common.api.alerting.AlertCode;
import com.apistation.common.api.alerting.AlertNotification;
import com.apistation.common.api.alerting.AlertNotifier;
import com.apistation.common.api.alerting.AlertTransition;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.EnumMap;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.locks.ReentrantLock;

final class AlertCoordinator {

    private final AlertSignalSampler sampler;
    private final AlertNotifier notifier;
    private final AlertingDiagnostics diagnostics;
    private final Clock clock;
    private final EnumMap<AlertCode, AlertPolicy> policies;
    private final EnumMap<AlertCode, PolicyState> states = new EnumMap<>(AlertCode.class);
    private final ReentrantLock samplingLock = new ReentrantLock();

    AlertCoordinator(
            AlertSignalSampler sampler,
            AlertNotifier notifier,
            AlertingDiagnostics diagnostics,
            AlertingProperties properties,
            Clock clock) {
        this.sampler = sampler;
        this.notifier = notifier;
        this.diagnostics = diagnostics;
        this.clock = clock;
        this.policies = policies(properties);
        for (AlertCode code : AlertCode.values()) {
            states.put(code, new PolicyState());
        }
    }

    AlertSampleResult runOnce() {
        if (!samplingLock.tryLock()) {
            return AlertSampleResult.concurrentSkip();
        }
        try {
            Map<AlertCode, AlertSignalReading> readings;
            try {
                readings = Objects.requireNonNull(sampler.sample(), "alert readings");
            } catch (RuntimeException exception) {
                diagnostics.recordSamplingFailure();
                return AlertSampleResult.samplingFailure();
            }
            Instant now = clock.instant();
            int evaluated = 0;
            int triggered = 0;
            int recovered = 0;
            int notificationFailures = 0;
            for (Map.Entry<AlertCode, AlertPolicy> entry : policies.entrySet()) {
                AlertSignalReading reading = readings.get(entry.getKey());
                if (reading == null) {
                    continue;
                }
                evaluated++;
                EvaluationResult result = evaluate(
                        entry.getValue(), states.get(entry.getKey()), reading, now);
                if (result.notification() == null) {
                    continue;
                }
                if (result.notification().transition() == AlertTransition.TRIGGERED) {
                    triggered++;
                } else {
                    recovered++;
                }
                try {
                    notifier.send(result.notification());
                } catch (RuntimeException exception) {
                    notificationFailures++;
                    diagnostics.recordNotificationFailure(entry.getKey());
                }
            }
            return new AlertSampleResult(
                    evaluated, triggered, recovered, notificationFailures, false, false);
        } finally {
            samplingLock.unlock();
        }
    }

    private static EvaluationResult evaluate(
            AlertPolicy policy,
            PolicyState state,
            AlertSignalReading reading,
            Instant now) {
        prune(state.failures, now.minus(policy.window()));
        if (policy.mode() == AlertPolicy.Mode.CONSECUTIVE && reading.healthy() > 0) {
            state.failures.clear();
        }
        if (reading.unhealthy() > 0
                && (policy.mode() == AlertPolicy.Mode.WINDOWED || reading.healthy() == 0)) {
            state.failures.addLast(new FailurePoint(now, reading.unhealthy()));
        }
        long observed = observed(state.failures);

        if (!state.active) {
            state.healthySince = null;
            if (observed < policy.threshold() || coolingDown(state.lastTransitionAt, policy.cooldown(), now)) {
                return EvaluationResult.none();
            }
            state.active = true;
            state.lastTransitionAt = now;
            return EvaluationResult.of(notification(
                    policy, AlertTransition.TRIGGERED, now, observed));
        }

        if (reading.unhealthy() > 0) {
            state.healthySince = null;
            return EvaluationResult.none();
        }
        if (state.healthySince == null) {
            if (policy.healthySignalRequiredForRecovery() && reading.healthy() == 0) {
                return EvaluationResult.none();
            }
            state.healthySince = now;
            return EvaluationResult.none();
        }
        if (Duration.between(state.healthySince, now).compareTo(policy.recoveryWindow()) < 0) {
            return EvaluationResult.none();
        }
        state.active = false;
        state.healthySince = null;
        state.failures.clear();
        state.lastTransitionAt = now;
        return EvaluationResult.of(notification(
                policy, AlertTransition.RECOVERED, now, 0));
    }

    private static AlertNotification notification(
            AlertPolicy policy,
            AlertTransition transition,
            Instant now,
            long observed) {
        return new AlertNotification(
                policy.code(), transition, now, observed, policy.threshold(), policy.window(),
                policy.recoveryWindow(), policy.cooldown());
    }

    private static void prune(Deque<FailurePoint> failures, Instant cutoff) {
        while (!failures.isEmpty() && failures.peekFirst().at().isBefore(cutoff)) {
            failures.removeFirst();
        }
    }

    private static long observed(Deque<FailurePoint> failures) {
        long total = 0;
        for (FailurePoint failure : failures) {
            if (Long.MAX_VALUE - total < failure.count()) {
                return Long.MAX_VALUE;
            }
            total += failure.count();
        }
        return total;
    }

    private static boolean coolingDown(Instant previous, Duration cooldown, Instant now) {
        return previous != null && now.isBefore(previous.plus(cooldown));
    }

    private static EnumMap<AlertCode, AlertPolicy> policies(AlertingProperties properties) {
        EnumMap<AlertCode, AlertPolicy> result = new EnumMap<>(AlertCode.class);
        add(result, AlertCode.PROVIDER_CONSECUTIVE_FAILURES,
                properties.providerConsecutiveFailures(), AlertPolicy.Mode.CONSECUTIVE, true);
        add(result, AlertCode.MYSQL_UNAVAILABLE,
                properties.mysqlUnavailable(), AlertPolicy.Mode.CONSECUTIVE, true);
        add(result, AlertCode.REDIS_UNAVAILABLE,
                properties.redisUnavailable(), AlertPolicy.Mode.CONSECUTIVE, true);
        add(result, AlertCode.TRAFFIC_PROTECTION_UNAVAILABLE,
                properties.trafficProtectionUnavailable(), AlertPolicy.Mode.WINDOWED, false);
        add(result, AlertCode.ORDER_FUNDS_ANOMALY,
                properties.orderFundsAnomaly(), AlertPolicy.Mode.WINDOWED, false);
        add(result, AlertCode.BATCH_JOB_FAILURE,
                properties.batchJobFailure(), AlertPolicy.Mode.WINDOWED, false);
        add(result, AlertCode.TRAFFIC_REJECTION_SURGE,
                properties.trafficRejectionSurge(), AlertPolicy.Mode.WINDOWED, false);
        return result;
    }

    private static void add(
            EnumMap<AlertCode, AlertPolicy> policies,
            AlertCode code,
            AlertingProperties.Policy configured,
            AlertPolicy.Mode mode,
            boolean healthySignalRequired) {
        policies.put(code, new AlertPolicy(
                code, configured.threshold(), configured.window(), configured.recoveryWindow(),
                configured.cooldown(), mode, healthySignalRequired));
    }

    record AlertSampleResult(
            int evaluated,
            int triggered,
            int recovered,
            int notificationFailures,
            boolean concurrentSkipped,
            boolean samplingFailed) {

        static AlertSampleResult concurrentSkip() {
            return new AlertSampleResult(0, 0, 0, 0, true, false);
        }

        static AlertSampleResult samplingFailure() {
            return new AlertSampleResult(0, 0, 0, 0, false, true);
        }
    }

    private static final class PolicyState {
        private final Deque<FailurePoint> failures = new ArrayDeque<>();
        private boolean active;
        private Instant healthySince;
        private Instant lastTransitionAt;
    }

    private record FailurePoint(Instant at, long count) {
    }

    private record EvaluationResult(AlertNotification notification) {
        private static EvaluationResult none() {
            return new EvaluationResult(null);
        }

        private static EvaluationResult of(AlertNotification notification) {
            return new EvaluationResult(notification);
        }
    }
}
