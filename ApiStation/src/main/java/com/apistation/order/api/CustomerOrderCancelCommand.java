package com.apistation.order.api;

public record CustomerOrderCancelCommand(
        Long userId,
        String orderNo,
        String reason,
        String traceId) {
}
