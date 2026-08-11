package com.apistation.common;

import com.apistation.common.api.visibility.CustomerDataVisibilityPolicy;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CustomerDataVisibilityPolicyTests {

    @Test
    void identityWindowStillStartsAtPurchaseTime() {
        LocalDateTime purchasedAt = LocalDateTime.of(2026, 8, 1, 10, 0);
        LocalDateTime deadline = purchasedAt.plusMinutes(20);

        assertEquals(deadline, CustomerDataVisibilityPolicy.deadline(purchasedAt, null));
        assertTrue(CustomerDataVisibilityPolicy.isVisible(
                purchasedAt, null, deadline.minusNanos(1)));
        assertFalse(CustomerDataVisibilityPolicy.isVisible(purchasedAt, null, deadline));
    }

    @Test
    void smsWindowStartsAtMessageReceiptAndCanOutliveNaturalExpiry() {
        LocalDateTime receivedAt = LocalDateTime.of(2026, 8, 1, 10, 45);
        LocalDateTime naturalExpiry = LocalDateTime.of(2026, 8, 1, 10, 50);
        LocalDateTime deadline = receivedAt.plusMinutes(20);

        assertEquals(deadline, CustomerDataVisibilityPolicy.smsProductDeadline(
                receivedAt, naturalExpiry));
        assertTrue(CustomerDataVisibilityPolicy.isSmsProductVisible(
                receivedAt, naturalExpiry, deadline.minusNanos(1)));
        assertFalse(CustomerDataVisibilityPolicy.isSmsProductVisible(
                receivedAt, naturalExpiry, deadline));
    }

    @Test
    void smsWithoutMessageUsesNaturalOrderExpiry() {
        LocalDateTime naturalExpiry = LocalDateTime.of(2026, 8, 1, 11, 0);

        assertEquals(naturalExpiry, CustomerDataVisibilityPolicy.smsProductDeadline(
                null, naturalExpiry));
        assertTrue(CustomerDataVisibilityPolicy.isSmsProductVisible(
                null, naturalExpiry, naturalExpiry.minusNanos(1)));
        assertFalse(CustomerDataVisibilityPolicy.isSmsProductVisible(
                null, naturalExpiry, naturalExpiry));
    }
}
