package com.apistation.provider.internal.infrastructure;

import com.apistation.provider.internal.application.ProviderReleaseJob;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@EnableConfigurationProperties(ProviderReleaseProperties.class)
@ConditionalOnProperty(
        prefix = "apistation.provider.release",
        name = "enabled",
        havingValue = "true")
class ProviderReleaseScheduler {

    private final ProviderReleaseJob job;
    private final ProviderReleaseProperties properties;

    ProviderReleaseScheduler(ProviderReleaseJob job, ProviderReleaseProperties properties) {
        this.job = job;
        this.properties = properties;
    }

    @Scheduled(
            initialDelayString = "${apistation.provider.release.initial-delay:2s}",
            fixedDelayString = "${apistation.provider.release.fixed-delay:5s}")
    void run() {
        job.runOnce(properties.batchSize());
    }
}
