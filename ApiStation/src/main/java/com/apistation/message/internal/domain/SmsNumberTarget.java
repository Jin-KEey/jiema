package com.apistation.message.internal.domain;

import java.util.Objects;

public record SmsNumberTarget(
        Long numberId,
        Long orderId,
        Long userId,
        Long providerId,
        String providerCode,
        String externalAllocationId,
        String orderNo,
        SmsNumberStatus status) {

    public SmsNumberTarget {
        requirePositive(numberId, "numberId");
        requirePositive(orderId, "orderId");
        requirePositive(userId, "userId");
        requirePositive(providerId, "providerId");
        providerCode = requireText(providerCode, "providerCode", 64);
        externalAllocationId = requireText(externalAllocationId, "externalAllocationId", 128);
        orderNo = requireText(orderNo, "orderNo", 64);
        status = Objects.requireNonNull(status, "status must not be null");
    }

    private static void requirePositive(Long value, String field) {
        if (value == null || value <= 0) {
            throw new IllegalArgumentException(field + " must be positive");
        }
    }

    private static String requireText(String value, String field, int maxLength) {
        Objects.requireNonNull(value, field + " must not be null");
        String normalized = value.strip();
        if (normalized.isEmpty() || normalized.length() > maxLength) {
            throw new IllegalArgumentException(field + " is invalid");
        }
        return normalized;
    }
}
