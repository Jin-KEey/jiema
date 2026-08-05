package com.apistation.order.internal.domain;

import java.time.LocalDateTime;
import java.util.Objects;

public record ExpiredOrderCandidate(
        Long orderId,
        Long userId,
        String orderNo,
        LocalDateTime expiresAt) {

    public ExpiredOrderCandidate {
        if (orderId == null || orderId <= 0) {
            throw new IllegalArgumentException("orderId must be positive");
        }
        if (userId == null || userId <= 0) {
            throw new IllegalArgumentException("userId must be positive");
        }
        Objects.requireNonNull(orderNo, "orderNo must not be null");
        Objects.requireNonNull(expiresAt, "expiresAt must not be null");
    }

    public OrderTimeoutCursor cursor() {
        return new OrderTimeoutCursor(expiresAt, orderId);
    }
}
