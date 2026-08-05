package com.apistation.order.internal.application;

import com.apistation.order.api.OrderStatus;

import java.time.LocalDateTime;

public record OrderQuery(
        Long userId,
        Long productSkuId,
        OrderStatus status,
        String orderNo,
        String keyword,
        LocalDateTime createdFrom,
        LocalDateTime createdTo,
        int page,
        int size) {
}
