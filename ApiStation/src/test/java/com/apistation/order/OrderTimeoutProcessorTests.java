package com.apistation.order;

import com.apistation.order.api.OrderFunds;
import com.apistation.order.api.OrderStatus;
import com.apistation.order.internal.application.OrderTimeoutProcessResult;
import com.apistation.order.internal.application.OrderTimeoutProcessor;
import com.apistation.order.internal.domain.ExpiredOrderCandidate;
import com.apistation.order.internal.domain.OrderOperatorType;
import com.apistation.order.internal.domain.OrderUserLockRepository;
import com.apistation.order.internal.domain.SmsOrder;
import com.apistation.order.internal.domain.SmsOrderRepository;
import com.apistation.order.internal.domain.SmsOrderStatusLog;
import com.apistation.order.internal.domain.SmsOrderStatusLogRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class OrderTimeoutProcessorTests {

    @Mock private SmsOrderRepository orderRepository;
    @Mock private SmsOrderStatusLogRepository statusLogRepository;
    @Mock private OrderUserLockRepository userLockRepository;
    @Mock private OrderFunds orderFunds;

    private OrderTimeoutProcessor processor;

    @BeforeEach
    void setUp() {
        processor = new OrderTimeoutProcessor(
                orderRepository, statusLogRepository, userLockRepository, orderFunds);
    }

    @Test
    void expiresLockedCreatedOrderWithSystemHistoryAndUnfreeze() {
        LocalDateTime deadline = LocalDateTime.of(2026, 8, 1, 12, 0);
        SmsOrder order = order(deadline.minusMinutes(20), deadline.minusMinutes(1));
        ExpiredOrderCandidate candidate = candidate(order);
        when(userLockRepository.lockUser(7L)).thenReturn(true);
        when(orderRepository.findByIdForUpdate(31L)).thenReturn(Optional.of(order));
        when(orderRepository.save(order)).thenReturn(order);
        when(statusLogRepository.save(any())).thenAnswer(invocation -> invocation.getArgument(0));

        OrderTimeoutProcessResult result = processor.expire(candidate, deadline);

        assertEquals(OrderTimeoutProcessResult.EXPIRED, result);
        assertEquals(OrderStatus.EXPIRED, order.status());
        verify(orderFunds).unfreeze("SO-TIMEOUT");
        ArgumentCaptor<SmsOrderStatusLog> history =
                ArgumentCaptor.forClass(SmsOrderStatusLog.class);
        verify(statusLogRepository).save(history.capture());
        assertEquals(OrderStatus.CREATED, history.getValue().fromStatus());
        assertEquals(OrderStatus.EXPIRED, history.getValue().toStatus());
        assertEquals("ORDER_EXPIRED", history.getValue().reasonCode());
        assertEquals("订单超过有效期", history.getValue().reasonMessage());
        assertEquals(OrderOperatorType.SYSTEM, history.getValue().operatorType());
        assertNull(history.getValue().operatorId());
        assertNull(history.getValue().traceId());
    }

    @Test
    void recheckSkipsFutureOrAlreadyChangedOrderWithoutSideEffects() {
        LocalDateTime now = LocalDateTime.of(2026, 8, 1, 12, 0);
        SmsOrder order = order(now.minusMinutes(1), now.plusMinutes(19));
        ExpiredOrderCandidate candidate = candidate(order);
        when(userLockRepository.lockUser(7L)).thenReturn(true);
        when(orderRepository.findByIdForUpdate(31L)).thenReturn(Optional.of(order));

        assertEquals(OrderTimeoutProcessResult.SKIPPED, processor.expire(candidate, now));

        verify(orderRepository, never()).save(any());
        verify(statusLogRepository, never()).save(any());
        verify(orderFunds, never()).unfreeze(any());
    }

    private static ExpiredOrderCandidate candidate(SmsOrder order) {
        return new ExpiredOrderCandidate(
                order.id(), order.userId(), order.orderNo(), order.expiresAt());
    }

    private static SmsOrder order(LocalDateTime createdAt, LocalDateTime expiresAt) {
        SmsOrder order = SmsOrder.create(
                "SO-TIMEOUT",
                7L,
                9L,
                "CN",
                "TELEGRAM",
                "Telegram",
                new BigDecimal("8.5000"),
                "CNY",
                "order-timeout-idem",
                "127.0.0.1",
                createdAt,
                expiresAt);
        ReflectionTestUtils.setField(order, "id", 31L);
        return order;
    }
}
