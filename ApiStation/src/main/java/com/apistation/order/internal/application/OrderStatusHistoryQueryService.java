package com.apistation.order.internal.application;

import com.apistation.common.api.error.BusinessException;
import com.apistation.common.api.visibility.CustomerDataVisibilityPolicy;
import com.apistation.order.api.OrderErrorCode;
import com.apistation.order.internal.domain.SmsOrder;
import com.apistation.order.internal.domain.SmsOrderRepository;
import com.apistation.order.internal.domain.SmsOrderStatusLogRepository;
import com.apistation.order.internal.domain.SmsOrderStatusLogSearchResult;
import org.springframework.stereotype.Service;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

import java.util.Locale;
import java.time.Clock;
import java.time.LocalDateTime;

@Service
public class OrderStatusHistoryQueryService {

    private final SmsOrderRepository orderRepository;
    private final SmsOrderStatusLogRepository historyRepository;
    private final Clock clock;

    @Autowired
    public OrderStatusHistoryQueryService(
            SmsOrderRepository orderRepository,
            SmsOrderStatusLogRepository historyRepository) {
        this(orderRepository, historyRepository, Clock.systemDefaultZone());
    }

    public OrderStatusHistoryQueryService(
            SmsOrderRepository orderRepository,
            SmsOrderStatusLogRepository historyRepository,
            Clock clock) {
        this.orderRepository = orderRepository;
        this.historyRepository = historyRepository;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public OrderStatusHistoryPage getMine(Long userId, String orderNo, int page, int size) {
        QueryRequest query = normalize(userId, orderNo, page, size);
        SmsOrder order = orderRepository
                .findByOrderNoAndUserId(query.orderNo(), query.userId())
                .orElseThrow(() -> new BusinessException(OrderErrorCode.ORDER_NOT_FOUND));
        if (!CustomerDataVisibilityPolicy.isSmsProductVisible(
                order.messageReceivedAt(), order.expiresAt(), LocalDateTime.now(clock))) {
            throw new BusinessException(OrderErrorCode.ORDER_NOT_FOUND);
        }
        SmsOrderStatusLogSearchResult result = historyRepository.findByOrderId(
                order.id(), query.page(), query.size());
        return new OrderStatusHistoryPage(
                order.orderNo(),
                result.items().stream().map(OrderStatusHistoryItem::from).toList(),
                query.page(),
                query.size(),
                result.totalElements(),
                result.totalPages());
    }

    @Transactional(readOnly = true)
    public AdminOrderStatusHistoryPage get(String orderNo, int page, int size) {
        QueryRequest query = normalize(null, orderNo, page, size);
        SmsOrder order = orderRepository.findByOrderNo(query.orderNo())
                .orElseThrow(() -> new BusinessException(OrderErrorCode.ORDER_NOT_FOUND));
        SmsOrderStatusLogSearchResult result = historyRepository.findByOrderId(
                order.id(), query.page(), query.size());
        return new AdminOrderStatusHistoryPage(
                order.orderNo(),
                result.items().stream().map(AdminOrderStatusHistoryItem::from).toList(),
                query.page(),
                query.size(),
                result.totalElements(),
                result.totalPages());
    }

    private static QueryRequest normalize(Long userId, String orderNo, int page, int size) {
        if ((userId != null && userId <= 0) || page < 0 || size < 1 || size > 100) {
            throw new BusinessException(OrderErrorCode.INVALID_QUERY);
        }
        if (orderNo == null || orderNo.isBlank()) {
            throw new BusinessException(OrderErrorCode.ORDER_NOT_FOUND);
        }
        String normalizedOrderNo = orderNo.strip();
        if (normalizedOrderNo.length() > 64) {
            throw new BusinessException(OrderErrorCode.ORDER_NOT_FOUND);
        }
        return new QueryRequest(
                userId, normalizedOrderNo.toUpperCase(Locale.ROOT), page, size);
    }

    private record QueryRequest(Long userId, String orderNo, int page, int size) {
    }
}
