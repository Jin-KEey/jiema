package com.apistation.product.internal.application;

public record PurgeServiceCommand(
        Long serviceId,
        long version,
        String reason,
        Long operatorId,
        String clientIp,
        String traceId) {
}
