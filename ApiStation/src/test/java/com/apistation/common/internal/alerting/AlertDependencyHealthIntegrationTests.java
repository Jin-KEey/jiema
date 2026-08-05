package com.apistation.common.internal.alerting;

import com.apistation.common.api.alerting.AlertCode;
import io.micrometer.core.instrument.MeterRegistry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.health.registry.HealthContributorRegistry;
import org.springframework.boot.health.registry.ReactiveHealthContributorRegistry;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

@ActiveProfiles("dev")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@EnabledIfEnvironmentVariable(named = "RUN_DEPENDENCY_HEALTH_INTEGRATION_TEST", matches = "true")
class AlertDependencyHealthIntegrationTests {

    private final MeterRegistry meterRegistry;
    private final HealthContributorRegistry healthRegistry;
    private final ReactiveHealthContributorRegistry reactiveHealthRegistry;

    @Autowired
    AlertDependencyHealthIntegrationTests(
            MeterRegistry meterRegistry,
            HealthContributorRegistry healthRegistry,
            ReactiveHealthContributorRegistry reactiveHealthRegistry) {
        this.meterRegistry = meterRegistry;
        this.healthRegistry = healthRegistry;
        this.reactiveHealthRegistry = reactiveHealthRegistry;
    }

    @Test
    void productionSamplerObservesLiveMysqlAndRedisAsHealthy() {
        MicrometerAlertSignalSampler sampler = new MicrometerAlertSignalSampler(
                meterRegistry, healthRegistry, reactiveHealthRegistry);

        Map<AlertCode, AlertSignalReading> readings = sampler.sample();

        assertEquals(new AlertSignalReading(0, 1), readings.get(AlertCode.MYSQL_UNAVAILABLE));
        assertEquals(new AlertSignalReading(0, 1), readings.get(AlertCode.REDIS_UNAVAILABLE));
    }
}
