package com.apistation.order.api;

public record CustomerOrderCreateCommand(
        Long userId,
        String skuCode,
        String idempotencyKey,
        String clientIp,
        String traceId,
        String receptionKeyword) {

    public CustomerOrderCreateCommand(
            Long userId, String skuCode, String idempotencyKey,
            String clientIp, String traceId) {
        this(userId, skuCode, idempotencyKey, clientIp, traceId, null);
    }
}
