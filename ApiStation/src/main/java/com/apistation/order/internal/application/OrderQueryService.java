package com.apistation.order.internal.application;

import com.apistation.common.api.error.BusinessException;
import com.apistation.common.api.visibility.CustomerDataVisibilityPolicy;
import com.apistation.order.api.OrderErrorCode;
import com.apistation.order.internal.domain.SmsOrder;
import com.apistation.order.internal.domain.SmsOrderRepository;
import com.apistation.order.internal.domain.SmsOrderSearchCriteria;
import com.apistation.order.internal.domain.SmsOrderSearchResult;
import org.springframework.stereotype.Service;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Locale;

@Service
public class OrderQueryService {

    private final SmsOrderRepository orderRepository;
    private final Clock clock;

    @Autowired
    public OrderQueryService(SmsOrderRepository orderRepository) {
        this(orderRepository, Clock.systemDefaultZone());
    }

    public OrderQueryService(SmsOrderRepository orderRepository, Clock clock) {
        this.orderRepository = orderRepository;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public OrderView getMine(Long userId, String orderNo) {
        if (userId == null || userId <= 0) {
            throw new BusinessException(OrderErrorCode.INVALID_QUERY);
        }
        String normalizedOrderNo = normalizeDetailOrderNo(orderNo);
        SmsOrder order = orderRepository.findByOrderNoAndUserId(normalizedOrderNo, userId)
                .orElseThrow(() -> new BusinessException(OrderErrorCode.ORDER_NOT_FOUND));
        if (!CustomerDataVisibilityPolicy.isSmsProductVisible(
                order.messageReceivedAt(), order.expiresAt(), LocalDateTime.now(clock))) {
            throw new BusinessException(OrderErrorCode.ORDER_NOT_FOUND);
        }
        return OrderView.from(order);
    }

    @Transactional(readOnly = true)
    public OrderPage searchMine(Long userId, OrderQuery query) {
        if (userId == null || userId <= 0 || query == null) {
            throw new BusinessException(OrderErrorCode.INVALID_QUERY);
        }
        NormalizedQuery normalized = normalize(new OrderQuery(
                userId,
                query.productSkuId(),
                query.status(),
                query.orderNo(),
                query.keyword(),
                query.createdFrom(),
                query.createdTo(),
                query.page(),
                query.size()));
        return search(normalized, null, null);
    }

    @Transactional(readOnly = true)
    public OrderView get(String orderNo) {
        String normalizedOrderNo = normalizeDetailOrderNo(orderNo);
        return orderRepository.findByOrderNo(normalizedOrderNo)
                .map(OrderView::from)
                .orElseThrow(() -> new BusinessException(OrderErrorCode.ORDER_NOT_FOUND));
    }

    @Transactional(readOnly = true)
    public OrderPage search(OrderQuery query) {
        NormalizedQuery normalized = normalize(query);
        return search(normalized, null, null);
    }

    private OrderPage search(
            NormalizedQuery normalized,
            LocalDateTime visibleCreatedAfter,
            LocalDateTime visibleExpiresAfter) {
        SmsOrderSearchResult result = orderRepository.search(
                new SmsOrderSearchCriteria(
                        normalized.userId(),
                        normalized.productSkuId(),
                        normalized.status(),
                        normalized.orderNo(),
                        normalized.keyword(),
                        normalized.createdFrom(),
                        normalized.createdTo(),
                        visibleCreatedAfter,
                        visibleExpiresAfter),
                normalized.page(),
                normalized.size());
        return new OrderPage(
                result.items().stream().map(OrderView::from).toList(),
                normalized.page(),
                normalized.size(),
                result.totalElements(),
                result.totalPages());
    }

    private static NormalizedQuery normalize(OrderQuery query) {
        if (query == null
                || query.page() < 0
                || query.size() < 1
                || query.size() > 100
                || query.userId() != null && query.userId() <= 0
                || query.productSkuId() != null && query.productSkuId() <= 0
                || query.createdFrom() != null && query.createdTo() != null
                && !query.createdFrom().isBefore(query.createdTo())) {
            throw new BusinessException(OrderErrorCode.INVALID_QUERY);
        }
        return new NormalizedQuery(
                query.userId(),
                query.productSkuId(),
                query.status(),
                normalizeOptional(query.orderNo(), 64, true),
                normalizeOptional(query.keyword(), 128, false),
                query.createdFrom(),
                query.createdTo(),
                query.page(),
                query.size());
    }

    private static String normalizeDetailOrderNo(String value) {
        if (value == null || value.isBlank()) {
            throw new BusinessException(OrderErrorCode.ORDER_NOT_FOUND);
        }
        String normalized = value.strip();
        if (normalized.length() > 64) {
            throw new BusinessException(OrderErrorCode.ORDER_NOT_FOUND);
        }
        return normalized.toUpperCase(Locale.ROOT);
    }

    private static String normalizeOptional(String value, int maxLength, boolean uppercase) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String normalized = value.strip();
        if (normalized.length() > maxLength) {
            throw new BusinessException(OrderErrorCode.INVALID_QUERY);
        }
        return uppercase ? normalized.toUpperCase(Locale.ROOT) : normalized;
    }

    private record NormalizedQuery(
            Long userId,
            Long productSkuId,
            com.apistation.order.api.OrderStatus status,
            String orderNo,
            String keyword,
            LocalDateTime createdFrom,
            LocalDateTime createdTo,
            int page,
            int size) {
    }
}
