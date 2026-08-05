package com.apistation.order;

import com.apistation.common.api.observability.OperationalMetrics;
import com.apistation.order.internal.application.OrderTimeoutJob;
import com.apistation.order.internal.application.OrderTimeoutProcessResult;
import com.apistation.order.internal.application.OrderTimeoutProcessor;
import com.apistation.order.internal.application.OrderTimeoutRunResult;
import com.apistation.order.internal.domain.ExpiredOrderCandidate;
import com.apistation.order.internal.domain.SmsOrderRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class OrderTimeoutJobTests {

    @Mock private SmsOrderRepository orderRepository;
    @Mock private OrderTimeoutProcessor processor;
    @Mock private OperationalMetrics operationalMetrics;

    @Test
    void advancesCursorAfterFailureAndContinuesWithLaterCandidates() {
        LocalDateTime expiry = LocalDateTime.of(2026, 8, 1, 10, 0);
        ExpiredOrderCandidate first = new ExpiredOrderCandidate(1L, 7L, "SO-1", expiry);
        ExpiredOrderCandidate second = new ExpiredOrderCandidate(2L, 7L, "SO-2", expiry);
        when(orderRepository.findExpiredActiveCandidates(any(), any(), anyInt()))
                .thenReturn(List.of(first, second), List.of());
        when(processor.expire(any(), any()))
                .thenThrow(new IllegalStateException("controlled"))
                .thenReturn(OrderTimeoutProcessResult.EXPIRED);

        OrderTimeoutRunResult result = new OrderTimeoutJob(orderRepository, processor)
                .runOnce(2, 10);

        assertEquals(new OrderTimeoutRunResult(2, 1, 0, 1), result);
    }

    @Test
    void rejectsUnboundedScanSettings() {
        OrderTimeoutJob job = new OrderTimeoutJob(orderRepository, processor);

        assertThrows(IllegalArgumentException.class, () -> job.runOnce(0, 10));
        assertThrows(IllegalArgumentException.class, () -> job.runOnce(501, 10));
        assertThrows(IllegalArgumentException.class, () -> job.runOnce(10, 0));
        assertThrows(IllegalArgumentException.class, () -> job.runOnce(10, 10_001));
    }

    @Test
    void wholeRunFailureIsMeasuredAndStillPropagated() {
        when(orderRepository.findExpiredActiveCandidates(any(), any(), anyInt()))
                .thenThrow(new IllegalStateException("controlled repository failure"));
        OrderTimeoutJob job = new OrderTimeoutJob(
                orderRepository, processor, operationalMetrics);

        assertThrows(IllegalStateException.class, () -> job.runOnce(10, 100));

        verify(operationalMetrics).recordJobItems("ORDER_TIMEOUT", "ERROR", 1);
    }
}
