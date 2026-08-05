package com.apistation.provider.internal.infrastructure;

import com.apistation.provider.internal.application.SmsOrderFlowJob;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@EnableConfigurationProperties(ProviderFlowProperties.class)
@ConditionalOnProperty(
        prefix = "apistation.message.protection",
        name = "enabled",
        havingValue = "true")
@ConditionalOnProperty(
        prefix = "apistation.provider.flow",
        name = "enabled",
        havingValue = "true")
class ProviderFlowScheduler {

    private final SmsOrderFlowJob job;
    private final ProviderFlowProperties properties;

    ProviderFlowScheduler(SmsOrderFlowJob job, ProviderFlowProperties properties) {
        this.job = job;
        this.properties = properties;
    }

    @Scheduled(
            initialDelayString = "${apistation.provider.flow.initial-delay:1s}",
            fixedDelayString = "${apistation.provider.flow.fixed-delay:2s}")
    void run() {
        job.runOnce(properties.batchSize());
    }
}
