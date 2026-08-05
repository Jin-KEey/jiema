package com.apistation.order;

import com.apistation.common.api.error.BusinessException;
import com.apistation.order.api.OrderErrorCode;
import com.apistation.order.api.OrderFunds;
import com.apistation.order.api.OrderStatus;
import com.apistation.order.internal.application.CancelOrderCommand;
import com.apistation.order.internal.application.CancelOrderResult;
import com.apistation.order.internal.application.OrderCancellationService;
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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class OrderCancellationServiceTests {

    @Mock private SmsOrderRepository orderRepository;
    @Mock private SmsOrderStatusLogRepository statusLogRepository;
    @Mock private OrderUserLockRepository userLockRepository;
    @Mock private OrderFunds orderFunds;

    private OrderCancellationService service;

    @BeforeEach
    void setUp() {
        service = new OrderCancellationService(
                orderRepository, statusLogRepository, userLockRepository, orderFunds);
    }

    @Test
    void cancelsOwnedCreatedOrderWithHistoryAndUnfreeze() {
        SmsOrder order = order();
        when(userLockRepository.lockUser(7L)).thenReturn(true);
        when(orderRepository.findOwnedForUpdate("SO-ONE", 7L)).thenReturn(Optional.of(order));
        when(orderRepository.save(order)).thenReturn(order);
        when(statusLogRepository.save(any())).thenAnswer(invocation -> invocation.getArgument(0));

        CancelOrderResult result = service.cancel(command(0L, " No longer needed "));

        assertTrue(result.cancelledNow());
        assertEquals(OrderStatus.CANCELLED, result.order().status());
        assertNotNull(result.order().cancelledAt());
        verify(orderFunds).unfreeze("SO-ONE");
        ArgumentCaptor<SmsOrderStatusLog> history =
                ArgumentCaptor.forClass(SmsOrderStatusLog.class);
        verify(statusLogRepository).save(history.capture());
        assertEquals(OrderStatus.CREATED, history.getValue().fromStatus());
        assertEquals(OrderStatus.CANCELLED, history.getValue().toStatus());
        assertEquals("USER_CANCELLED", history.getValue().reasonCode());
        assertEquals("No longer needed", history.getValue().reasonMessage());
        assertEquals(OrderOperatorType.USER, history.getValue().operatorType());
        assertEquals(7L, history.getValue().operatorId());
        assertEquals("trace-cancel", history.getValue().traceId());
    }

    @Test
    void alreadyCancelledOrderIsAReadOnlyReplayEvenWithStaleVersion() {
        SmsOrder order = order();
        order.cancel(0, LocalDateTime.now());
        when(userLockRepository.lockUser(7L)).thenReturn(true);
        when(orderRepository.findOwnedForUpdate("SO-ONE", 7L)).thenReturn(Optional.of(order));

        CancelOrderResult result = service.cancel(command(99L, "retry"));

        assertFalse(result.cancelledNow());
        assertEquals(OrderStatus.CANCELLED, result.order().status());
        verify(orderRepository, never()).save(any());
        verify(statusLogRepository, never()).save(any());
        verify(orderFunds, never()).unfreeze(any());
    }

    @Test
    void missingForeignStaleAndNonCreatedOrdersUseStableErrors() {
        when(userLockRepository.lockUser(7L)).thenReturn(true);
        when(orderRepository.findOwnedForUpdate("SO-ONE", 7L)).thenReturn(Optional.empty());
        assertError(OrderErrorCode.ORDER_NOT_FOUND, command(0L, "missing"));

        SmsOrder stale = order();
        when(orderRepository.findOwnedForUpdate("SO-ONE", 7L)).thenReturn(Optional.of(stale));
        assertError(OrderErrorCode.STATE_CONFLICT, command(1L, "stale"));

        SmsOrder completed = order();
        ReflectionTestUtils.setField(completed, "status", OrderStatus.COMPLETED);
        when(orderRepository.findOwnedForUpdate("SO-ONE", 7L)).thenReturn(Optional.of(completed));
        assertError(OrderErrorCode.ORDER_NOT_CANCELLABLE, command(0L, "completed"));

        verify(orderRepository, never()).save(any());
        verify(statusLogRepository, never()).save(any());
        verify(orderFunds, never()).unfreeze(any());
    }

    @Test
    void malformedCommandIsRejectedBeforeLocks() {
        assertError(OrderErrorCode.INVALID_CANCEL_REQUEST, command(-1L, "reason"));
        assertError(OrderErrorCode.INVALID_CANCEL_REQUEST, command(0L, "line\nbreak"));
        assertError(OrderErrorCode.INVALID_CANCEL_REQUEST, command(0L, " "));

        verify(userLockRepository, never()).lockUser(any());
        verify(orderRepository, never()).findOwnedForUpdate(any(), any());
    }

    private void assertError(OrderErrorCode expected, CancelOrderCommand command) {
        BusinessException exception = assertThrows(
                BusinessException.class,
                () -> service.cancel(command));
        assertEquals(expected, exception.errorCode());
    }

    private static CancelOrderCommand command(Long version, String reason) {
        return new CancelOrderCommand(7L, " so-one ", version, reason, "trace-cancel");
    }

    private static SmsOrder order() {
        LocalDateTime now = LocalDateTime.now();
        SmsOrder order = SmsOrder.create(
                "SO-ONE",
                7L,
                9L,
                "CN",
                "TELEGRAM",
                "Telegram",
                new BigDecimal("8.5000"),
                "CNY",
                "order-idem",
                "127.0.0.1",
                now,
                now.plusMinutes(20));
        ReflectionTestUtils.setField(order, "id", 31L);
        return order;
    }
}
