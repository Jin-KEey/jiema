package com.apistation.common.internal.alerting;

import com.apistation.common.api.alerting.AlertNotifier;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.health.registry.HealthContributorRegistry;
import org.springframework.boot.health.registry.ReactiveHealthContributorRegistry;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

import java.time.Clock;

@Configuration(proxyBeanMethods = false)
@EnableScheduling
@ConditionalOnProperty(
        prefix = "apistation.alerting",
        name = "enabled",
        havingValue = "true")
class AlertingConfiguration {

    @Bean
    AlertingDiagnostics alertingDiagnostics(MeterRegistry meterRegistry) {
        return new AlertingDiagnostics(meterRegistry);
    }

    @Bean
    @ConditionalOnMissingBean(AlertNotifier.class)
    AlertNotifier alertNotifier(MeterRegistry meterRegistry) {
        return new MicrometerAlertNotifier(meterRegistry);
    }

    @Bean
    AlertSignalSampler alertSignalSampler(
            MeterRegistry meterRegistry,
            ObjectProvider<HealthContributorRegistry> healthRegistry,
            ObjectProvider<ReactiveHealthContributorRegistry> reactiveHealthRegistry) {
        return new MicrometerAlertSignalSampler(
                meterRegistry, healthRegistry.getIfAvailable(), reactiveHealthRegistry.getIfAvailable());
    }

    @Bean
    AlertCoordinator alertCoordinator(
            AlertSignalSampler sampler,
            AlertNotifier notifier,
            AlertingDiagnostics diagnostics,
            AlertingProperties properties) {
        return new AlertCoordinator(
                sampler, notifier, diagnostics, properties, Clock.systemUTC());
    }

    @Bean
    AlertSamplingScheduler alertSamplingScheduler(AlertCoordinator coordinator) {
        return new AlertSamplingScheduler(coordinator);
    }
}
