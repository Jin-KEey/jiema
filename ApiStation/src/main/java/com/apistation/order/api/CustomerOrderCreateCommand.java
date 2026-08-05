package com.apistation.order.api;

public record CustomerOrderCreateCommand(
        Long userId,
        String skuCode,
        String idempotencyKey,
        String clientIp,
        String traceId) {
}
