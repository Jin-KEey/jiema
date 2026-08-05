package com.apistation.order.internal.domain;

import java.util.Objects;

public record OrderLockCandidate(Long orderId, Long userId, String orderNo) {

    public OrderLockCandidate {
        if (orderId == null || orderId <= 0 || userId == null || userId <= 0) {
            throw new IllegalArgumentException("order lock identity is invalid");
        }
        Objects.requireNonNull(orderNo, "orderNo must not be null");
    }
}
