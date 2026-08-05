package com.apistation.order;

import com.apistation.common.api.error.BusinessException;
import com.apistation.order.api.OrderErrorCode;
import com.apistation.order.api.OrderFunds;
import com.apistation.order.api.OrderMessageCompletionCommand;
import com.apistation.order.api.OrderMessageCompletionResult;
import com.apistation.order.api.OrderStatus;
import com.apistation.order.internal.application.OrderMessageCompletionService;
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
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class OrderMessageCompletionServiceTests {

    @Mock private SmsOrderRepository orderRepository;
    @Mock private SmsOrderStatusLogRepository statusLogRepository;
    @Mock private OrderUserLockRepository userLockRepository;
    @Mock private OrderFunds orderFunds;

    private OrderMessageCompletionService service;

    @BeforeEach
    void setUp() {
        service = new OrderMessageCompletionService(
                orderRepository, statusLogRepository, userLockRepository, orderFunds);
    }

    @Test
    void completesWaitingOrderWithTwoSystemTransitionsAndDebit() {
        SmsOrder order = order(OrderStatus.WAITING_MESSAGE);
        when(userLockRepository.lockUser(7L)).thenReturn(true);
        when(orderRepository.findOwnedForUpdate("SO-MESSAGE", 7L)).thenReturn(Optional.of(order));
        when(orderRepository.save(order)).thenReturn(order);
        when(statusLogRepository.save(any())).thenAnswer(invocation -> invocation.getArgument(0));

        OrderMessageCompletionResult result = service.complete(command());

        assertTrue(result.completedNow());
        assertEquals(OrderStatus.COMPLETED, result.status());
        verify(orderFunds).debit("SO-MESSAGE");
        ArgumentCaptor<SmsOrderStatusLog> history =
                ArgumentCaptor.forClass(SmsOrderStatusLog.class);
        verify(statusLogRepository, org.mockito.Mockito.times(2)).save(history.capture());
        List<SmsOrderStatusLog> entries = history.getAllValues();
        assertEquals(OrderStatus.WAITING_MESSAGE, entries.get(0).fromStatus());
        assertEquals(OrderStatus.MESSAGE_RECEIVED, entries.get(0).toStatus());
        assertEquals("MESSAGE_RECEIVED", entries.get(0).reasonCode());
        assertEquals(OrderStatus.MESSAGE_RECEIVED, entries.get(1).fromStatus());
        assertEquals(OrderStatus.COMPLETED, entries.get(1).toStatus());
        assertEquals("ORDER_COMPLETED", entries.get(1).reasonCode());
        assertEquals(OrderOperatorType.SYSTEM, entries.get(0).operatorType());
        assertEquals(OrderOperatorType.SYSTEM, entries.get(1).operatorType());
    }

    @Test
    void completedReplayDoesNotWriteHistoryOrFundsAgain() {
        SmsOrder order = order(OrderStatus.COMPLETED);
        when(userLockRepository.lockUser(7L)).thenReturn(true);
        when(orderRepository.findOwnedForUpdate("SO-MESSAGE", 7L)).thenReturn(Optional.of(order));

        OrderMessageCompletionResult result = service.complete(command());

        assertFalse(result.completedNow());
        verify(orderRepository, never()).save(any());
        verify(statusLogRepository, never()).save(any());
        verify(orderFunds, never()).debit(any());
    }

    @Test
    void nonWaitingOrderUsesStableConflictWithoutWrites() {
        SmsOrder order = order(OrderStatus.CREATED);
        when(userLockRepository.lockUser(7L)).thenReturn(true);
        when(orderRepository.findOwnedForUpdate("SO-MESSAGE", 7L)).thenReturn(Optional.of(order));

        BusinessException exception = assertThrows(
                BusinessException.class, () -> service.complete(command()));

        assertEquals(OrderErrorCode.ORDER_NOT_READY_FOR_MESSAGE, exception.errorCode());
        verify(orderRepository, never()).save(any());
        verify(statusLogRepository, never()).save(any());
        verify(orderFunds, never()).debit(any());
    }

    private static OrderMessageCompletionCommand command() {
        LocalDateTime receivedAt = LocalDateTime.of(2026, 8, 1, 12, 1);
        return new OrderMessageCompletionCommand(
                7L, "SO-MESSAGE", receivedAt, receivedAt.plusSeconds(1));
    }

    private static SmsOrder order(OrderStatus status) {
        LocalDateTime now = LocalDateTime.of(2026, 8, 1, 12, 0);
        SmsOrder order = SmsOrder.create(
                "SO-MESSAGE", 7L, 9L, "CN", "TELEGRAM", "Telegram",
                new BigDecimal("8.5000"), "CNY", "message-idem", "127.0.0.1",
                now, now.plusMinutes(20));
        ReflectionTestUtils.setField(order, "id", 31L);
        ReflectionTestUtils.setField(order, "status", status);
        return order;
    }
}
