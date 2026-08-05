package com.apistation.common.api.alerting;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AlertNotificationTests {

    @Test
    void notificationContractOnlyExposesWhitelistedLowCardinalityFields() {
        AlertNotification notification = new AlertNotification(
                AlertCode.ORDER_FUNDS_ANOMALY,
                AlertTransition.TRIGGERED,
                Instant.parse("2026-08-04T00:00:00Z"),
                2,
                2,
                Duration.ofMinutes(5),
                Duration.ofMinutes(5),
                Duration.ofMinutes(15));

        assertEquals(
                Set.of("alertCode", "severity", "transition"),
                notification.labels().keySet());
        assertEquals("ORDER_FUNDS_ANOMALY", notification.labels().get("alertCode"));
        assertEquals(AlertSeverity.CRITICAL, notification.severity());
        assertTrue(notification.body().contains("状态=TRIGGERED"));
        assertTrue(notification.body().contains("阈值=2"));

        String serializedView = notification.labels() + notification.body();
        for (String forbidden : Set.of(
                "userId", "apiClientId", "clientIp", "requestId", "orderNo",
                "transactionNo", "phoneNumber", "message", "verificationCode",
                "secret", "signature", "nonce", "exception", "/open-api/")) {
            assertFalse(serializedView.toLowerCase().contains(forbidden.toLowerCase()),
                    () -> "notification contains forbidden field " + forbidden);
        }
    }
}
