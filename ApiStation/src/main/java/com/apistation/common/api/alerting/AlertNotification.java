package com.apistation.common.api.alerting;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Objects;

/**
 * 只允许固定告警目录、数值和时长进入通知，杜绝任意标签或原始异常正文。
 */
public record AlertNotification(
        AlertCode code,
        AlertTransition transition,
        Instant occurredAt,
        long observedValue,
        long threshold,
        Duration window,
        Duration recoveryWindow,
        Duration cooldown) {

    public AlertNotification {
        Objects.requireNonNull(code, "code");
        Objects.requireNonNull(transition, "transition");
        Objects.requireNonNull(occurredAt, "occurredAt");
        requirePositive(window, "window");
        requirePositive(recoveryWindow, "recoveryWindow");
        requirePositive(cooldown, "cooldown");
        if (observedValue < 0) {
            throw new IllegalArgumentException("observedValue must not be negative");
        }
        if (threshold <= 0) {
            throw new IllegalArgumentException("threshold must be positive");
        }
    }

    public AlertSeverity severity() {
        return code.severity();
    }

    public Map<String, String> labels() {
        return Map.of(
                "alertCode", code.name(),
                "severity", severity().name(),
                "transition", transition.name());
    }

    public String body() {
        return "%s；状态=%s；信号=%s；观测值=%d；阈值=%d；持续窗口=%s；恢复窗口=%s；冷却=%s"
                .formatted(
                        code.summary(), transition.name(), code.signalSource(), observedValue,
                        threshold, window, recoveryWindow, cooldown);
    }

    private static void requirePositive(Duration value, String field) {
        Objects.requireNonNull(value, field);
        if (value.isZero() || value.isNegative()) {
            throw new IllegalArgumentException(field + " must be positive");
        }
    }
}
