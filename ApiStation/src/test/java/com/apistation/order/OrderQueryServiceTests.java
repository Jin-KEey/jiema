package com.apistation.order;

import com.apistation.common.api.error.BusinessException;
import com.apistation.order.api.OrderErrorCode;
import com.apistation.order.api.OrderStatus;
import com.apistation.order.internal.application.OrderPage;
import com.apistation.order.internal.application.OrderQuery;
import com.apistation.order.internal.application.OrderQueryService;
import com.apistation.order.internal.application.OrderView;
import com.apistation.order.internal.domain.SmsOrder;
import com.apistation.order.internal.domain.SmsOrderRepository;
import com.apistation.order.internal.domain.SmsOrderSearchCriteria;
import com.apistation.order.internal.domain.SmsOrderSearchResult;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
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
class OrderQueryServiceTests {

    @Mock private SmsOrderRepository orderRepository;

    private OrderQueryService service;

    @BeforeEach
    void setUp() {
        service = new OrderQueryService(
                orderRepository,
                Clock.fixed(Instant.parse("2026-08-01T10:10:00Z"), ZoneOffset.UTC));
    }

    @Test
    void mineDetailUsesOwnerScopedLookupAndNormalizesOrderNumber() {
        SmsOrder order = order("SO-ONE", 7L, 9L, "Telegram");
        when(orderRepository.findByOrderNoAndUserId("SO-ONE", 7L))
                .thenReturn(Optional.of(order));

        OrderView result = service.getMine(7L, " so-one ");

        assertEquals("SO-ONE", result.orderNo());
        assertEquals(7L, result.userId());
        verify(orderRepository).findByOrderNoAndUserId("SO-ONE", 7L);
        verify(orderRepository, never()).findByOrderNo("SO-ONE");
    }

    @Test
    void mineSearchOverridesCallerUserAndNormalizesFilters() {
        SmsOrder order = order("SO-ONE", 7L, 9L, "Telegram");
        when(orderRepository.search(org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.eq(1), org.mockito.ArgumentMatchers.eq(20)))
                .thenReturn(new SmsOrderSearchResult(List.of(order), 1, 1));
        LocalDateTime from = LocalDateTime.of(2026, 8, 1, 0, 0);
        LocalDateTime to = from.plusDays(1);

        OrderPage result = service.searchMine(7L, new OrderQuery(
                999L, 9L, OrderStatus.CREATED, " so-one ", " Telegram ",
                from, to, 1, 20));

        assertEquals(1, result.items().size());
        ArgumentCaptor<SmsOrderSearchCriteria> criteria =
                ArgumentCaptor.forClass(SmsOrderSearchCriteria.class);
        verify(orderRepository).search(criteria.capture(),
                org.mockito.ArgumentMatchers.eq(1), org.mockito.ArgumentMatchers.eq(20));
        assertEquals(7L, criteria.getValue().userId());
        assertEquals("SO-ONE", criteria.getValue().orderNo());
        assertEquals("Telegram", criteria.getValue().keyword());
        assertEquals(from, criteria.getValue().createdFrom());
        assertEquals(to, criteria.getValue().createdTo());
        assertNull(criteria.getValue().visibleCreatedAfter());
        assertNull(criteria.getValue().visibleExpiresAfter());
    }

    @Test
    void waitingDetailUsesNaturalExpiryAndReceivedDetailUsesMessageWindow() {
        LocalDateTime createdAt = LocalDateTime.of(2026, 8, 1, 9, 50);
        SmsOrder expired = order("SO-OLD", 7L, 9L, "Telegram", createdAt, createdAt.plusHours(1));
        when(orderRepository.findByOrderNoAndUserId("SO-OLD", 7L))
                .thenReturn(Optional.of(expired));

        assertEquals("SO-OLD", service.getMine(7L, "SO-OLD").orderNo());

        ReflectionTestUtils.setField(expired, "messageReceivedAt", createdAt);

        BusinessException hidden = assertThrows(
                BusinessException.class,
                () -> service.getMine(7L, "SO-OLD"));
        assertEquals(OrderErrorCode.ORDER_NOT_FOUND, hidden.errorCode());

        when(orderRepository.findByOrderNo("SO-OLD")).thenReturn(Optional.of(expired));
        assertEquals("SO-OLD", service.get("SO-OLD").orderNo());
    }

    @Test
    void invalidPaginationIdentifiersAndTimeRangeAreRejectedBeforeRepositoryAccess() {
        assertInvalid(new OrderQuery(null, null, null, null, null, null, null, -1, 20));
        assertInvalid(new OrderQuery(null, null, null, null, null, null, null, 0, 101));
        assertInvalid(new OrderQuery(null, 0L, null, null, null, null, null, 0, 20));
        LocalDateTime time = LocalDateTime.of(2026, 8, 1, 0, 0);
        assertInvalid(new OrderQuery(null, null, null, null, null, time, time, 0, 20));

        verify(orderRepository, never()).search(
                org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.anyInt(),
                org.mockito.ArgumentMatchers.anyInt());
    }

    @Test
    void missingOrForeignDetailsAlwaysReturnStableNotFound() {
        when(orderRepository.findByOrderNoAndUserId("SO-MISSING", 7L))
                .thenReturn(Optional.empty());
        BusinessException mine = assertThrows(
                BusinessException.class, () -> service.getMine(7L, "SO-MISSING"));
        assertEquals(OrderErrorCode.ORDER_NOT_FOUND, mine.errorCode());

        when(orderRepository.findByOrderNo("SO-MISSING")).thenReturn(Optional.empty());
        BusinessException admin = assertThrows(
                BusinessException.class, () -> service.get("SO-MISSING"));
        assertEquals(OrderErrorCode.ORDER_NOT_FOUND, admin.errorCode());
    }

    private void assertInvalid(OrderQuery query) {
        BusinessException exception = assertThrows(
                BusinessException.class, () -> service.search(query));
        assertEquals(OrderErrorCode.INVALID_QUERY, exception.errorCode());
    }

    private static SmsOrder order(String orderNo, Long userId, Long skuId, String skuName) {
        LocalDateTime now = LocalDateTime.of(2026, 8, 1, 10, 0);
        return order(orderNo, userId, skuId, skuName, now, now.plusMinutes(20));
    }

    private static SmsOrder order(
            String orderNo,
            Long userId,
            Long skuId,
            String skuName,
            LocalDateTime createdAt,
            LocalDateTime expiresAt) {
        return SmsOrder.create(
                orderNo,
                userId,
                skuId,
                "CN",
                "TELEGRAM",
                skuName,
                new BigDecimal("1.2345"),
                "CNY",
                "secret-idempotency-key",
                "127.0.0.1",
                createdAt,
                expiresAt);
    }
}
