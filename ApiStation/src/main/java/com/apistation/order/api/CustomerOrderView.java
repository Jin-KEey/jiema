package com.apistation.order.api;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public record CustomerOrderView(
        String orderNo,
        String skuCode,
        String countryCode,
        String serviceCode,
        String serviceName,
        BigDecimal salePrice,
        String currency,
        OrderStatus status,
        LocalDateTime expiresAt,
        LocalDateTime createdAt) {
}
