package com.apistation.observability;

import com.apistation.common.api.alerting.AlertCode;
import com.apistation.common.api.alerting.AlertNotification;
import com.apistation.common.api.alerting.AlertNotifier;
import com.apistation.common.api.alerting.AlertTransition;
import io.micrometer.core.instrument.MeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Duration;
import java.time.Instant;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ActiveProfiles("test")
@SpringBootTest(properties = {
        "apistation.alerting.enabled=true",
        "apistation.alerting.initial-delay=1d"
})
@AutoConfigureMockMvc
class AlertingIntegrationTests {

    private final AlertNotifier notifier;
    private final MeterRegistry meterRegistry;
    private final MockMvc mockMvc;

    @Autowired
    AlertingIntegrationTests(
            AlertNotifier notifier,
            MeterRegistry meterRegistry,
            MockMvc mockMvc) {
        this.notifier = notifier;
        this.meterRegistry = meterRegistry;
        this.mockMvc = mockMvc;
    }

    @Test
    void safeDefaultNotifierPublishesTriggerAndRecoveryAsAdminOnlyMetrics() throws Exception {
        AlertNotification triggered = notification(AlertTransition.TRIGGERED);
        AlertNotification recovered = notification(AlertTransition.RECOVERED);

        notifier.send(triggered);
        assertEquals(1, activeGauge());
        notifier.send(recovered);
        assertEquals(0, activeGauge());
        assertEquals(1, notificationCount(AlertTransition.TRIGGERED));
        assertEquals(1, notificationCount(AlertTransition.RECOVERED));

        mockMvc.perform(get("/actuator/metrics/apistation.alert.notifications"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/actuator/metrics/apistation.alert.notifications")
                        .with(user("user").roles("USER")))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/actuator/metrics/apistation.alert.notifications")
                        .with(user("admin").roles("ADMIN")))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString("requestId"))))
                .andExpect(content().string(not(containsString("orderNo"))))
                .andExpect(content().string(not(containsString("clientIp"))))
                .andExpect(content().string(not(containsString("exception"))));
    }

    private double activeGauge() {
        var gauge = meterRegistry.find("apistation.alert.active")
                .tags(
                        "code", AlertCode.BATCH_JOB_FAILURE.name(),
                        "severity", AlertCode.BATCH_JOB_FAILURE.severity().name())
                .gauge();
        assertNotNull(gauge);
        return gauge.value();
    }

    private double notificationCount(AlertTransition transition) {
        var counter = meterRegistry.find("apistation.alert.notifications")
                .tags(
                        "code", AlertCode.BATCH_JOB_FAILURE.name(),
                        "severity", AlertCode.BATCH_JOB_FAILURE.severity().name(),
                        "transition", transition.name())
                .counter();
        assertNotNull(counter);
        return counter.count();
    }

    private static AlertNotification notification(AlertTransition transition) {
        return new AlertNotification(
                AlertCode.BATCH_JOB_FAILURE,
                transition,
                Instant.parse("2026-08-04T00:00:00Z"),
                transition == AlertTransition.TRIGGERED ? 1 : 0,
                1,
                Duration.ofMinutes(5),
                Duration.ofMinutes(5),
                Duration.ofMinutes(15));
    }
}
