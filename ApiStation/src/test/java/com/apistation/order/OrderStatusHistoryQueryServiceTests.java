package com.apistation.order;

import com.apistation.common.api.error.BusinessException;
import com.apistation.order.api.OrderErrorCode;
import com.apistation.order.api.OrderStatus;
import com.apistation.order.internal.application.AdminOrderStatusHistoryPage;
import com.apistation.order.internal.application.OrderStatusHistoryPage;
import com.apistation.order.internal.application.OrderStatusHistoryQueryService;
import com.apistation.order.internal.domain.OrderOperatorType;
import com.apistation.order.internal.domain.SmsOrder;
import com.apistation.order.internal.domain.SmsOrderRepository;
import com.apistation.order.internal.domain.SmsOrderStatusLog;
import com.apistation.order.internal.domain.SmsOrderStatusLogRepository;
import com.apistation.order.internal.domain.SmsOrderStatusLogSearchResult;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class OrderStatusHistoryQueryServiceTests {

    @Mock private SmsOrderRepository orderRepository;
    @Mock private SmsOrderStatusLogRepository historyRepository;

    private OrderStatusHistoryQueryService service;

    @BeforeEach
    void setUp() {
        service = new OrderStatusHistoryQueryService(
                orderRepository,
                historyRepository,
                Clock.fixed(Instant.parse("2026-08-01T09:10:00Z"), ZoneOffset.UTC));
    }

    @Test
    void ownerHistoryUsesOwnedOrderAndRedactsInternalReasonDetails() {
        SmsOrder order = order();
        SmsOrderStatusLog created = SmsOrderStatusLog.orderCreated(
                order, 7L, "trace-created", LocalDateTime.of(2026, 8, 1, 9, 0));
        SmsOrderStatusLog internal = internalHistory(order);
        when(orderRepository.findByOrderNoAndUserId("SO-ONE", 7L))
                .thenReturn(Optional.of(order));
        when(historyRepository.findByOrderId(31L, 0, 20))
                .thenReturn(new SmsOrderStatusLogSearchResult(List.of(created, internal), 2, 1));

        OrderStatusHistoryPage result = service.getMine(7L, " so-one ", 0, 20);

        assertEquals("SO-ONE", result.orderNo());
        assertEquals(2, result.totalElements());
        assertEquals("用户创建订单", result.items().getFirst().reasonMessage());
        assertEquals("PROVIDER_INTERNAL", result.items().get(1).reasonCode());
        assertNull(result.items().get(1).reasonMessage());
        assertEquals(OrderOperatorType.PROVIDER, result.items().get(1).operatorType());
        verify(orderRepository, never()).findByOrderNo("SO-ONE");
    }

    @Test
    void adminHistoryRetainsOperatorTraceAndRawReasonForAudit() {
        SmsOrder order = order();
        SmsOrderStatusLog internal = internalHistory(order);
        when(orderRepository.findByOrderNo("SO-ONE")).thenReturn(Optional.of(order));
        when(historyRepository.findByOrderId(31L, 1, 1))
                .thenReturn(new SmsOrderStatusLogSearchResult(List.of(internal), 2, 2));

        AdminOrderStatusHistoryPage result = service.get("so-one", 1, 1);

        assertEquals(2, result.totalElements());
        assertEquals(2, result.totalPages());
        assertEquals("provider raw secret", result.items().getFirst().reasonMessage());
        assertEquals(88L, result.items().getFirst().operatorId());
        assertEquals("provider-trace", result.items().getFirst().traceId());
    }

    @Test
    void customerHistoryIsHiddenTwentyMinutesAfterMessageReceipt() {
        SmsOrder order = order();
        ReflectionTestUtils.setField(order, "createdAt", LocalDateTime.of(2026, 8, 1, 8, 50));
        ReflectionTestUtils.setField(order, "expiresAt", LocalDateTime.of(2026, 8, 1, 10, 0));
        ReflectionTestUtils.setField(
                order, "messageReceivedAt", LocalDateTime.of(2026, 8, 1, 8, 50));
        when(orderRepository.findByOrderNoAndUserId("SO-ONE", 7L))
                .thenReturn(Optional.of(order));

        assertError(
                OrderErrorCode.ORDER_NOT_FOUND,
                () -> service.getMine(7L, "SO-ONE", 0, 20));
        verify(historyRepository, never()).findByOrderId(31L, 0, 20);
    }

    @Test
    void foreignAndMissingOrdersAreNotFoundBeforeHistoryRead() {
        when(orderRepository.findByOrderNoAndUserId("SO-ONE", 7L))
                .thenReturn(Optional.empty());
        assertError(OrderErrorCode.ORDER_NOT_FOUND, () -> service.getMine(7L, "SO-ONE", 0, 20));

        when(orderRepository.findByOrderNo("SO-MISSING")).thenReturn(Optional.empty());
        assertError(OrderErrorCode.ORDER_NOT_FOUND, () -> service.get("SO-MISSING", 0, 20));

        verify(historyRepository, never()).findByOrderId(31L, 0, 20);
    }

    @Test
    void invalidPageUserAndOrderNumberAreRejectedBeforeRepositories() {
        assertError(OrderErrorCode.INVALID_QUERY, () -> service.getMine(0L, "SO-ONE", 0, 20));
        assertError(OrderErrorCode.INVALID_QUERY, () -> service.getMine(7L, "SO-ONE", -1, 20));
        assertError(OrderErrorCode.INVALID_QUERY, () -> service.get("SO-ONE", 0, 101));
        assertError(OrderErrorCode.ORDER_NOT_FOUND, () -> service.get(" ", 0, 20));

        verify(orderRepository, never()).findByOrderNoAndUserId("SO-ONE", 7L);
        verify(orderRepository, never()).findByOrderNo("SO-ONE");
    }

    private void assertError(OrderErrorCode expected, ThrowingOperation operation) {
        BusinessException exception = assertThrows(BusinessException.class, operation::run);
        assertEquals(expected, exception.errorCode());
    }

    private static SmsOrder order() {
        LocalDateTime now = LocalDateTime.of(2026, 8, 1, 9, 0);
        SmsOrder order = SmsOrder.create(
                "SO-ONE",
                7L,
                9L,
                "CN",
                "TELEGRAM",
                "Telegram",
                new BigDecimal("8.5000"),
                "CNY",
                "history-idem",
                "127.0.0.1",
                now,
                now.plusMinutes(20));
        ReflectionTestUtils.setField(order, "id", 31L);
        return order;
    }

    private static SmsOrderStatusLog internalHistory(SmsOrder order) {
        SmsOrderStatusLog history = SmsOrderStatusLog.orderCreated(
                order, 7L, "trace", LocalDateTime.of(2026, 8, 1, 9, 1));
        ReflectionTestUtils.setField(history, "fromStatus", OrderStatus.CREATED);
        ReflectionTestUtils.setField(history, "toStatus", OrderStatus.ALLOCATING);
        ReflectionTestUtils.setField(history, "reasonCode", "PROVIDER_INTERNAL");
        ReflectionTestUtils.setField(history, "reasonMessage", "provider raw secret");
        ReflectionTestUtils.setField(history, "operatorType", OrderOperatorType.PROVIDER);
        ReflectionTestUtils.setField(history, "operatorId", 88L);
        ReflectionTestUtils.setField(history, "traceId", "provider-trace");
        return history;
    }

    @FunctionalInterface
    private interface ThrowingOperation {
        void run();
    }
}
