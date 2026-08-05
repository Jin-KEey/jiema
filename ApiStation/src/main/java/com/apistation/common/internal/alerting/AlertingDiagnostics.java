package com.apistation.common.internal.alerting;

import com.apistation.common.api.alerting.AlertCode;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;

final class AlertingDiagnostics {

    private final MeterRegistry meterRegistry;

    AlertingDiagnostics(MeterRegistry meterRegistry) {
        this.meterRegistry = meterRegistry;
    }

    void recordSamplingFailure() {
        record("SAMPLING", "UNKNOWN");
    }

    void recordNotificationFailure(AlertCode code) {
        record("NOTIFICATION", code.name());
    }

    private void record(String phase, String code) {
        try {
            Counter.builder("apistation.alert.internal.failures")
                    .tags("phase", phase, "code", code)
                    .register(meterRegistry)
                    .increment();
        } catch (RuntimeException ignored) {
            // Alert diagnostics must not escape into scheduled jobs or business processing.
        }
    }
}
