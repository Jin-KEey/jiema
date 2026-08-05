package com.apistation.common.internal.alerting;

import com.apistation.common.api.alerting.AlertCode;
import com.apistation.common.api.alerting.AlertNotification;
import com.apistation.common.api.alerting.AlertNotifier;
import com.apistation.common.api.alerting.AlertTransition;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;

import java.util.EnumMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 无外部平台时的安全生产实现：通过专用计数器和活动状态 Gauge 暴露触发/恢复闭环。
 */
final class MicrometerAlertNotifier implements AlertNotifier {

    private final MeterRegistry meterRegistry;
    private final EnumMap<AlertCode, AtomicInteger> activeStates = new EnumMap<>(AlertCode.class);

    MicrometerAlertNotifier(MeterRegistry meterRegistry) {
        this.meterRegistry = meterRegistry;
        for (AlertCode code : AlertCode.values()) {
            AtomicInteger state = new AtomicInteger();
            activeStates.put(code, state);
            Gauge.builder("apistation.alert.active", state, AtomicInteger::get)
                    .tags("code", code.name(), "severity", code.severity().name())
                    .description("ApiStation active alert state")
                    .register(meterRegistry);
        }
    }

    @Override
    public void send(AlertNotification notification) {
        Counter.builder("apistation.alert.notifications")
                .tags(
                        "code", notification.code().name(),
                        "severity", notification.severity().name(),
                        "transition", notification.transition().name())
                .description("ApiStation alert trigger and recovery notifications")
                .register(meterRegistry)
                .increment();
        activeStates.get(notification.code()).set(
                notification.transition() == AlertTransition.TRIGGERED ? 1 : 0);
    }
}
