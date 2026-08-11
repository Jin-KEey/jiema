package com.apistation.order;

import com.apistation.order.api.OrderStatus;
import com.apistation.order.internal.domain.OrderCancellationOutcome;
import com.apistation.order.internal.domain.OrderExpirationOutcome;
import com.apistation.order.internal.domain.OrderMessageCompletionOutcome;
import com.apistation.order.internal.domain.SmsOrder;
import com.apistation.product.api.ProductType;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SmsOrderTests {

    @Test
    void createsImmutableCommercialSnapshotInCreatedState() {
        LocalDateTime now = LocalDateTime.of(2026, 7, 31, 12, 0);

        SmsOrder order = order(new BigDecimal("1.25"), now, now.plusMinutes(20));

        assertEquals(OrderStatus.CREATED, order.status());
        assertEquals(new BigDecimal("1.2500"), order.salePrice());
        assertEquals(now, order.createdAt());
        assertEquals(now.plusMinutes(20), order.expiresAt());
        assertTrue(order.matchesCreateRequest(9L));
        assertFalse(order.matchesCreateRequest(10L));
    }

    @Test
    void rejectsUnsupportedMoneyPrecisionAndNonFutureExpiry() {
        LocalDateTime now = LocalDateTime.of(2026, 7, 31, 12, 0);

        assertThrows(
                IllegalArgumentException.class,
                () -> order(new BigDecimal("1.00001"), now, now.plusMinutes(1)));
        assertThrows(
                IllegalArgumentException.class,
                () -> order(new BigDecimal("1.0000"), now, now));
    }

    @Test
    void generalSmsRequiresKeywordAndIncludesItInIdempotencyIdentity() {
        LocalDateTime now = LocalDateTime.of(2026, 8, 8, 12, 0);
        SmsOrder order = SmsOrder.create(
                "SO-GENERAL", 7L, 9L, "CN", "GENERAL", "通用短信",
                ProductType.GENERAL_SMS, "网易", new BigDecimal("1.0000"),
                "CNY", "idem-general", "127.0.0.1", now, now.plusMinutes(20));

        assertEquals(ProductType.GENERAL_SMS, order.productTypeSnapshot());
        assertEquals("网易", order.receptionKeyword());
        assertTrue(order.matchesCreateRequest(9L, " 网易 "));
        assertFalse(order.matchesCreateRequest(9L, "百度"));
        assertThrows(IllegalArgumentException.class, () -> SmsOrder.create(
                "SO-GENERAL-EMPTY", 7L, 9L, "CN", "GENERAL", "通用短信",
                ProductType.GENERAL_SMS, null, new BigDecimal("1.0000"),
                "CNY", "idem-general-empty", "127.0.0.1", now, now.plusMinutes(20)));
    }

    @Test
    void cancellationRequiresCurrentVersionAndReleasableStateButReplayIsIdempotent() {
        LocalDateTime now = LocalDateTime.of(2026, 8, 1, 12, 0);
        SmsOrder order = order(new BigDecimal("1.0000"), now, now.plusMinutes(20));

        assertEquals(OrderCancellationOutcome.VERSION_CONFLICT, order.cancel(1, now.plusMinutes(1)));
        assertEquals(OrderStatus.CREATED, order.status());
        assertEquals(OrderCancellationOutcome.CANCELLED, order.cancel(0, now.plusMinutes(2)));
        assertEquals(OrderStatus.CANCELLED, order.status());
        assertEquals(now.plusMinutes(2), order.cancelledAt());
        assertEquals(
                OrderCancellationOutcome.ALREADY_CANCELLED,
                order.cancel(99, now.plusMinutes(3)));
        assertEquals(now.plusMinutes(2), order.cancelledAt());
    }

    @Test
    void expirationChangesAnyFundReservingStateAtOrAfterItsDeadline() {
        LocalDateTime now = LocalDateTime.of(2026, 8, 1, 12, 0);
        SmsOrder order = order(new BigDecimal("1.0000"), now, now.plusMinutes(20));

        assertEquals(
                OrderExpirationOutcome.NOT_ELIGIBLE,
                order.expire(now.plusMinutes(19)));
        assertEquals(OrderStatus.CREATED, order.status());
        assertEquals(
                OrderExpirationOutcome.EXPIRED,
                order.expire(now.plusMinutes(20)));
        assertEquals(OrderStatus.EXPIRED, order.status());
        assertEquals(
                OrderExpirationOutcome.NOT_ELIGIBLE,
                order.expire(now.plusMinutes(21)));
        assertEquals(OrderStatus.EXPIRED, order.status());
    }

    @Test
    void providerAllocationTransitionsAreExplicitAndIdempotent() {
        LocalDateTime now = LocalDateTime.of(2026, 8, 2, 12, 0);
        SmsOrder order = order(new BigDecimal("1.0000"), now, now.plusMinutes(20));

        assertTrue(order.beginAllocation(3L));
        assertFalse(order.beginAllocation(3L));
        assertTrue(order.recordNumberAllocation(3L, new BigDecimal("0.1000"), now.plusSeconds(1)));
        assertTrue(order.beginWaitingMessage());
        assertFalse(order.beginWaitingMessage());
        assertEquals(OrderStatus.WAITING_MESSAGE, order.status());
        assertEquals(new BigDecimal("0.1000"), order.providerCost());
        assertEquals(now.plusSeconds(1), order.allocatedAt());

        assertEquals(
                OrderExpirationOutcome.EXPIRED,
                order.expire(now.plusMinutes(20)));
        assertEquals(OrderStatus.EXPIRED, order.status());
    }

    @Test
    void messageCompletionOnlyChangesWaitingOrderAndIsIdempotent() {
        LocalDateTime now = LocalDateTime.of(2026, 8, 1, 12, 0);
        SmsOrder order = order(new BigDecimal("1.0000"), now, now.plusMinutes(20));

        assertEquals(
                OrderMessageCompletionOutcome.NOT_READY,
                order.completeFromMessage(now.plusMinutes(1), now.plusMinutes(2)));
        ReflectionTestUtils.setField(order, "status", OrderStatus.WAITING_MESSAGE);
        assertEquals(
                OrderMessageCompletionOutcome.COMPLETED,
                order.completeFromMessage(now.plusMinutes(1), now.plusMinutes(2)));
        assertEquals(OrderStatus.COMPLETED, order.status());
        assertEquals(now.plusMinutes(1), order.messageReceivedAt());
        assertEquals(now.plusMinutes(2), order.completedAt());
        assertEquals(
                OrderMessageCompletionOutcome.ALREADY_COMPLETED,
                order.completeFromMessage(now.plusMinutes(3), now.plusMinutes(4)));
        assertEquals(now.plusMinutes(1), order.messageReceivedAt());
        assertEquals(now.plusMinutes(2), order.completedAt());
    }

    private static SmsOrder order(
            BigDecimal salePrice,
            LocalDateTime createdAt,
            LocalDateTime expiresAt) {
        return SmsOrder.create(
                "SO-TEST",
                7L,
                9L,
                "CN",
                "TELEGRAM",
                "Telegram",
                salePrice,
                "CNY",
                "idem-1",
                "127.0.0.1",
                createdAt,
                expiresAt);
    }
}
