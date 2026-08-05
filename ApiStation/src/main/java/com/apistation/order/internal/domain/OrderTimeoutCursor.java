package com.apistation.order.internal.domain;

import java.time.LocalDateTime;
import java.util.Objects;

public record OrderTimeoutCursor(LocalDateTime expiresAt, Long orderId) {

    public OrderTimeoutCursor {
        Objects.requireNonNull(expiresAt, "expiresAt must not be null");
        if (orderId == null || orderId <= 0) {
            throw new IllegalArgumentException("orderId must be positive");
        }
    }
}
