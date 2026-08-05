package com.apistation.order.internal.application;

public record CreateOrderCommand(
        Long userId,
        Long skuId,
        String idempotencyKey,
        String clientIp,
        String traceId) {
}
