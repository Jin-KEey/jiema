package com.apistation.order.internal.domain;

import com.apistation.order.api.OrderStatus;

import java.time.LocalDateTime;

public record SmsOrderSearchCriteria(
        Long userId,
        Long productSkuId,
        OrderStatus status,
        String orderNo,
        String keyword,
        LocalDateTime createdFrom,
        LocalDateTime createdTo,
        LocalDateTime visibleCreatedAfter,
        LocalDateTime visibleExpiresAfter) {
}
