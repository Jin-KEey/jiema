package com.apistation.order.api;

import java.util.Objects;

public record OrderMessageCompletionResult(
        String orderNo,
        OrderStatus status,
        boolean completedNow) {

    public OrderMessageCompletionResult {
        orderNo = Objects.requireNonNull(orderNo, "orderNo must not be null");
        status = Objects.requireNonNull(status, "status must not be null");
    }
}
