package com.apistation.product.internal.application;

public record RestoreServiceCommand(
        Long serviceId,
        long version,
        String reason,
        Long operatorId,
        String clientIp,
        String traceId) {
}
