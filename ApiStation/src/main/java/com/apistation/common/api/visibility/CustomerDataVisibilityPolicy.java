package com.apistation.common.api.visibility;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Objects;

/**
 * Website customer visibility boundary for short-lived delivery data.
 * Administrative, audit, wallet and order facts are intentionally not deleted.
 */
public final class CustomerDataVisibilityPolicy {

    public static final Duration VISIBILITY_WINDOW = Duration.ofMinutes(20);

    private CustomerDataVisibilityPolicy() {
    }

    public static LocalDateTime deadline(LocalDateTime createdAt, LocalDateTime naturalExpiresAt) {
        LocalDateTime windowDeadline = createdAt.plus(VISIBILITY_WINDOW);
        if (naturalExpiresAt == null || windowDeadline.isBefore(naturalExpiresAt)) {
            return windowDeadline;
        }
        return naturalExpiresAt;
    }

    public static boolean isVisible(
            LocalDateTime createdAt,
            LocalDateTime naturalExpiresAt,
            LocalDateTime now) {
        return deadline(createdAt, naturalExpiresAt).isAfter(now);
    }

    public static LocalDateTime createdAfter(LocalDateTime now) {
        return now.minus(VISIBILITY_WINDOW);
    }

    /**
     * SMS product content remains available while the number is naturally active. Once a
     * message arrives, its own twenty-minute viewing window replaces the natural deadline.
     */
    public static LocalDateTime smsProductDeadline(
            LocalDateTime messageReceivedAt,
            LocalDateTime naturalExpiresAt) {
        if (messageReceivedAt != null) {
            return messageReceivedAt.plus(VISIBILITY_WINDOW);
        }
        return Objects.requireNonNull(naturalExpiresAt, "naturalExpiresAt must not be null");
    }

    public static boolean isSmsProductVisible(
            LocalDateTime messageReceivedAt,
            LocalDateTime naturalExpiresAt,
            LocalDateTime now) {
        return smsProductDeadline(messageReceivedAt, naturalExpiresAt).isAfter(now);
    }
}
