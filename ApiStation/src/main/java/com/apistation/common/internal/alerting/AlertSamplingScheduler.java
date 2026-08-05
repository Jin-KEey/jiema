package com.apistation.common.internal.alerting;

import org.springframework.scheduling.annotation.Scheduled;

final class AlertSamplingScheduler {

    private final AlertCoordinator coordinator;

    AlertSamplingScheduler(AlertCoordinator coordinator) {
        this.coordinator = coordinator;
    }

    @Scheduled(
            initialDelayString = "${apistation.alerting.initial-delay:30s}",
            fixedDelayString = "${apistation.alerting.fixed-delay:30s}")
    void sample() {
        coordinator.runOnce();
    }
}
