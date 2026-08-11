package com.apistation.order.internal.application;

public record CreateOrderCommand(
        Long userId,
        Long skuId,
        String idempotencyKey,
        String clientIp,
        String traceId,
        String receptionKeyword) {

    public CreateOrderCommand(
            Long userId, Long skuId, String idempotencyKey,
            String clientIp, String traceId) {
        this(userId, skuId, idempotencyKey, clientIp, traceId, null);
    }
}
