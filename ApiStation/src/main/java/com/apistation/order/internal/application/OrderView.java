package com.apistation.order.internal.application;

import com.apistation.order.api.OrderStatus;
import com.apistation.order.internal.domain.SmsOrder;
import com.apistation.product.api.ProductType;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public record OrderView(
        String orderNo,
        Long userId,
        Long productSkuId,
        String countryCode,
        String serviceCode,
        String skuName,
        BigDecimal salePrice,
        String currency,
        OrderStatus status,
        LocalDateTime allocatedAt,
        LocalDateTime messageReceivedAt,
        LocalDateTime completedAt,
        LocalDateTime cancelledAt,
        LocalDateTime expiresAt,
        long version,
        LocalDateTime createdAt,
        LocalDateTime updatedAt,
        ProductType productType,
        String receptionKeyword) {

    static OrderView from(SmsOrder order) {
        return new OrderView(
                order.orderNo(),
                order.userId(),
                order.productSkuId(),
                order.countryCodeSnapshot(),
                order.serviceCodeSnapshot(),
                order.skuNameSnapshot(),
                order.salePrice(),
                order.currency(),
                order.status(),
                order.allocatedAt(),
                order.messageReceivedAt(),
                order.completedAt(),
                order.cancelledAt(),
                order.expiresAt(),
                order.version(),
                order.createdAt(),
                order.updatedAt(),
                order.productTypeSnapshot(),
                order.receptionKeyword());
    }
}
