package com.apistation.order.api;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public record CustomerOrderDetailView(
        String orderNo,
        String skuCode,
        String countryCode,
        String serviceCode,
        String serviceName,
        BigDecimal salePrice,
        String currency,
        OrderStatus status,
        LocalDateTime allocatedAt,
        LocalDateTime messageReceivedAt,
        LocalDateTime completedAt,
        LocalDateTime cancelledAt,
        LocalDateTime expiresAt,
        LocalDateTime createdAt,
        LocalDateTime updatedAt) {
}
