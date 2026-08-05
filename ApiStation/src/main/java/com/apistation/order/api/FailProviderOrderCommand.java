package com.apistation.order.api;

import java.time.LocalDateTime;

public record FailProviderOrderCommand(
        String orderNo,
        Long providerId,
        String failureCode,
        String failureMessage,
        LocalDateTime failedAt) {
}
