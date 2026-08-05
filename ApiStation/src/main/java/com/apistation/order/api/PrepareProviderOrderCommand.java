package com.apistation.order.api;

import java.time.LocalDateTime;

public record PrepareProviderOrderCommand(
        String orderNo,
        Long providerId,
        LocalDateTime preparedAt) {
}
