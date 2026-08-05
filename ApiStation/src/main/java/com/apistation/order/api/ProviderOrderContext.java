package com.apistation.order.api;

import java.time.LocalDateTime;

public record ProviderOrderContext(
        Long orderId,
        Long userId,
        String orderNo,
        Long productSkuId,
        String countryCode,
        String serviceCode,
        OrderStatus status,
        Long providerId,
        LocalDateTime expiresAt,
        boolean stateChanged) {
}
