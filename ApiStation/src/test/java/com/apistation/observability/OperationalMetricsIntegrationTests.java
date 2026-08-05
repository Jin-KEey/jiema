package com.apistation.observability;

import com.apistation.common.api.observability.OperationalMetrics;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Meter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Duration;
import java.util.Map;
import java.util.Set;

import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ActiveProfiles("test")
@SpringBootTest
@AutoConfigureMockMvc
class OperationalMetricsIntegrationTests {

    private static final Map<String, Set<String>> ALLOWED_TAGS = Map.ofEntries(
            Map.entry("apistation.order.creation", Set.of(
                    "application", "channel", "outcome", "reason")),
            Map.entry("apistation.order.terminal", Set.of(
                    "application", "status", "trigger")),
            Map.entry("apistation.order.funds", Set.of(
                    "application", "operation", "outcome")),
            Map.entry("apistation.provider.call", Set.of(
                    "application", "provider", "operation", "outcome")),
            Map.entry("apistation.order.number.allocation", Set.of(
                    "application", "provider", "outcome")),
            Map.entry("apistation.order.message.arrival", Set.of(
                    "application", "provider", "outcome")),
            Map.entry("apistation.risk.rejections", Set.of("application", "type")),
            Map.entry("apistation.risk.unavailable", Set.of("application")),
            Map.entry("apistation.openapi.requests", Set.of(
                    "application", "outcome", "code")),
            Map.entry("apistation.jobs.items", Set.of(
                    "application", "job", "outcome")),
            Map.entry("apistation.alert.notifications", Set.of(
                    "application", "code", "severity", "transition")),
            Map.entry("apistation.alert.active", Set.of(
                    "application", "code", "severity")),
            Map.entry("apistation.alert.internal.failures", Set.of(
                    "application", "phase", "code")));

    private final OperationalMetrics operationalMetrics;
    private final MeterRegistry meterRegistry;
    private final MockMvc mockMvc;

    @Autowired
    OperationalMetricsIntegrationTests(
            OperationalMetrics operationalMetrics,
            MeterRegistry meterRegistry,
            MockMvc mockMvc) {
        this.operationalMetrics = operationalMetrics;
        this.meterRegistry = meterRegistry;
        this.mockMvc = mockMvc;
    }

    @Test
    void coreMetricsUseOnlyControlledLowCardinalityTags() {
        double websiteCreatedBefore = timerCount(
                "apistation.order.creation", "channel", "WEBSITE",
                "outcome", "CREATED", "reason", "NONE");
        double unknownCreationBefore = timerCount(
                "apistation.order.creation", "channel", "UNKNOWN",
                "outcome", "UNKNOWN", "reason", "UNKNOWN");
        double expiredItemsBefore = counterCount(
                "apistation.jobs.items", "job", "ORDER_TIMEOUT", "outcome", "EXPIRED");
        operationalMetrics.recordOrderCreation(
                "WEBSITE", "CREATED", "NONE", Duration.ofMillis(12));
        operationalMetrics.recordOrderCreation(
                "user-42", "order-123", "secret=value", Duration.ofMillis(1));
        operationalMetrics.recordOrderTerminal("COMPLETED", "MESSAGE");
        operationalMetrics.recordOrderFunds("DEBIT", "SUCCESS");
        operationalMetrics.recordProviderCall(
                "MOCK", "ACQUIRE_NUMBER", "SUCCESS", Duration.ofMillis(7));
        operationalMetrics.recordNumberAllocation(
                "MOCK", "SUCCESS", Duration.ofMillis(7));
        operationalMetrics.recordMessageArrival(
                "MOCK", "SUCCESS", Duration.ofSeconds(3));
        operationalMetrics.recordRiskRejection("BLACKLIST");
        operationalMetrics.recordRiskUnavailable();
        operationalMetrics.recordOpenApiRequest(
                "SUCCESS", "COMMON_SUCCESS", Duration.ofMillis(5));
        operationalMetrics.recordJobItems("ORDER_TIMEOUT", "EXPIRED", 2);

        assertEquals(websiteCreatedBefore + 1, timerCount(
                "apistation.order.creation", "channel", "WEBSITE",
                "outcome", "CREATED", "reason", "NONE"));
        assertEquals(unknownCreationBefore + 1, timerCount(
                "apistation.order.creation", "channel", "UNKNOWN",
                "outcome", "UNKNOWN", "reason", "UNKNOWN"));
        assertEquals(expiredItemsBefore + 2, counterCount(
                "apistation.jobs.items", "job", "ORDER_TIMEOUT", "outcome", "EXPIRED"));

        for (Meter meter : meterRegistry.getMeters()) {
            String name = meter.getId().getName();
            if (!name.startsWith("apistation.")) {
                continue;
            }
            Set<String> allowed = ALLOWED_TAGS.get(name);
            assertNotNull(allowed, () -> "unregistered custom metric: " + name);
            meter.getId().getTags().forEach(tag -> {
                assertTrue(allowed.contains(tag.getKey()),
                        () -> name + " contains uncontrolled tag " + tag.getKey());
                assertTrue(!tag.getValue().contains("user-42")
                                && !tag.getValue().contains("order-123")
                                && !tag.getValue().contains("secret"),
                        () -> name + " contains a sensitive or high-cardinality tag value");
            });
        }
    }

    private double timerCount(String name, String... tags) {
        Timer timer = meterRegistry.find(name).tags(tags).timer();
        return timer == null ? 0 : timer.count();
    }

    private double counterCount(String name, String... tags) {
        Counter counter = meterRegistry.find(name).tags(tags).counter();
        return counter == null ? 0 : counter.count();
    }

    @Test
    void metricsEndpointRequiresAdminAndDoesNotExposeUnsafeActuatorEndpoints() throws Exception {
        operationalMetrics.recordRiskRejection("RATE_LIMIT");

        mockMvc.perform(get("/actuator/metrics"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/actuator/metrics").with(user("user").roles("USER")))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/actuator/metrics").with(user("admin").roles("ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.names", hasItem("apistation.risk.rejections")));
        mockMvc.perform(get("/actuator/metrics/apistation.risk.rejections")
                        .with(user("admin").roles("ADMIN")))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString("userId"))))
                .andExpect(content().string(not(containsString("requestId"))))
                .andExpect(content().string(not(containsString("clientIp"))));
        mockMvc.perform(get("/actuator/env").with(user("admin").roles("ADMIN")))
                .andExpect(status().isForbidden());
    }
}
