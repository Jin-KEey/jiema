package com.apistation.order.internal.application;

import com.apistation.order.api.OrderStatus;
import com.apistation.order.internal.domain.SmsOrder;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public record OrderItem(
        Long id,
        String orderNo,
        Long userId,
        Long productSkuId,
        String countryCode,
        String serviceCode,
        String skuName,
        BigDecimal salePrice,
        String currency,
        OrderStatus status,
        LocalDateTime expiresAt,
        long version,
        LocalDateTime createdAt,
        LocalDateTime updatedAt) {

    static OrderItem from(SmsOrder order) {
        return new OrderItem(
                order.id(),
                order.orderNo(),
                order.userId(),
                order.productSkuId(),
                order.countryCodeSnapshot(),
                order.serviceCodeSnapshot(),
                order.skuNameSnapshot(),
                order.salePrice(),
                order.currency(),
                order.status(),
                order.expiresAt(),
                order.version(),
                order.createdAt(),
                order.updatedAt());
    }
}
