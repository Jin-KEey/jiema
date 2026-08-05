package com.apistation.product.internal.application;

public record DeleteServiceCommand(
        Long serviceId,
        long version,
        String reason,
        Long operatorId,
        String clientIp,
        String traceId) {
}
