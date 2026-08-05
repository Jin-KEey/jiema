package com.apistation.order.internal.infrastructure;

import com.apistation.order.internal.application.OrderTimeoutJob;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(
        prefix = "apistation.order.timeout",
        name = "enabled",
        havingValue = "true",
        matchIfMissing = true)
class OrderTimeoutScheduler {

    private final OrderTimeoutJob timeoutJob;
    private final OrderTimeoutProperties properties;

    OrderTimeoutScheduler(
            OrderTimeoutJob timeoutJob,
            OrderTimeoutProperties properties) {
        this.timeoutJob = timeoutJob;
        this.properties = properties;
    }

    @Scheduled(
            initialDelayString = "${apistation.order.timeout.initial-delay:10s}",
            fixedDelayString = "${apistation.order.timeout.fixed-delay:30s}")
    void expireOrders() {
        timeoutJob.runOnce(properties.batchSize(), properties.maxPerRun());
    }
}
