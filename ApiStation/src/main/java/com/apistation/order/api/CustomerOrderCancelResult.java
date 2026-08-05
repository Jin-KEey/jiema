package com.apistation.order.api;

import java.time.LocalDateTime;

public record CustomerOrderCancelResult(
        String orderNo,
        OrderStatus status,
        LocalDateTime cancelledAt,
        boolean cancelledNow) {
}
