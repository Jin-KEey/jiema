package com.apistation.product.internal.application;

public record RestoreSkuCommand(
        Long skuId,
        long version,
        String reason,
        Long operatorId,
        String clientIp,
        String traceId) {
}
