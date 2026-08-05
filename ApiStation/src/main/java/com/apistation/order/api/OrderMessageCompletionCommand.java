package com.apistation.order.api;

import java.time.LocalDateTime;
import java.util.Objects;

public record OrderMessageCompletionCommand(
        Long userId,
        String orderNo,
        LocalDateTime messageReceivedAt,
        LocalDateTime completedAt) {

    public OrderMessageCompletionCommand {
        if (userId == null || userId <= 0) {
            throw new IllegalArgumentException("userId must be positive");
        }
        orderNo = requireText(orderNo, 64, "orderNo");
        messageReceivedAt = Objects.requireNonNull(
                messageReceivedAt, "messageReceivedAt must not be null");
        completedAt = Objects.requireNonNull(completedAt, "completedAt must not be null");
        if (completedAt.isBefore(messageReceivedAt)) {
            throw new IllegalArgumentException("completedAt must not be before messageReceivedAt");
        }
    }

    private static String requireText(String value, int maxLength, String field) {
        Objects.requireNonNull(value, field + " must not be null");
        String normalized = value.strip();
        if (normalized.isEmpty() || normalized.length() > maxLength) {
            throw new IllegalArgumentException(field + " has invalid length");
        }
        return normalized;
    }
}
