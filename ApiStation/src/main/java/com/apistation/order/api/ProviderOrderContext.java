package com.apistation.order.api;

import com.apistation.product.api.ProductType;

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
        boolean stateChanged,
        ProductType productType,
        String receptionKeyword) {

    public ProviderOrderContext(
            Long orderId, Long userId, String orderNo, Long productSkuId,
            String countryCode, String serviceCode, OrderStatus status,
            Long providerId, LocalDateTime expiresAt, boolean stateChanged) {
        this(orderId, userId, orderNo, productSkuId, countryCode, serviceCode,
                status, providerId, expiresAt, stateChanged,
                ProductType.VERIFICATION_CODE, null);
    }
}
