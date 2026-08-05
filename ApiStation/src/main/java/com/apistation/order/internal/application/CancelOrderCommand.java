package com.apistation.order.internal.application;

public record CancelOrderCommand(
        Long userId,
        String orderNo,
        Long expectedVersion,
        String reason,
        String traceId) {
}
