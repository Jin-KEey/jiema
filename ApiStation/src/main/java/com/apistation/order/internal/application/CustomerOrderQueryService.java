package com.apistation.order.internal.application;

import com.apistation.common.api.error.BusinessException;
import com.apistation.common.api.visibility.CustomerDataVisibilityPolicy;
import com.apistation.order.api.CustomerOrderDetailView;
import com.apistation.order.api.CustomerOrderReader;
import com.apistation.order.api.OrderErrorCode;
import com.apistation.order.internal.domain.SmsOrder;
import com.apistation.order.internal.domain.SmsOrderRepository;
import com.apistation.product.api.ProductSkuIdentity;
import com.apistation.product.api.ProductSkuIdentityReader;
import org.springframework.stereotype.Service;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Locale;

@Service
public class CustomerOrderQueryService implements CustomerOrderReader {

    private final SmsOrderRepository orderRepository;
    private final ProductSkuIdentityReader productSkuIdentityReader;
    private final Clock clock;

    @Autowired
    public CustomerOrderQueryService(
            SmsOrderRepository orderRepository,
            ProductSkuIdentityReader productSkuIdentityReader) {
        this(orderRepository, productSkuIdentityReader, Clock.systemDefaultZone());
    }

    public CustomerOrderQueryService(
            SmsOrderRepository orderRepository,
            ProductSkuIdentityReader productSkuIdentityReader,
            Clock clock) {
        this.orderRepository = orderRepository;
        this.productSkuIdentityReader = productSkuIdentityReader;
        this.clock = clock;
    }

    @Override
    @Transactional(readOnly = true)
    public CustomerOrderDetailView getOwned(Long userId, String orderNo) {
        if (userId == null || userId <= 0) {
            throw new BusinessException(OrderErrorCode.INVALID_QUERY);
        }
        String normalizedOrderNo = normalizeOrderNo(orderNo);
        SmsOrder order = orderRepository.findByOrderNoAndUserId(normalizedOrderNo, userId)
                .orElseThrow(() -> new BusinessException(OrderErrorCode.ORDER_NOT_FOUND));
        if (!CustomerDataVisibilityPolicy.isSmsProductVisible(
                order.messageReceivedAt(), order.expiresAt(), LocalDateTime.now(clock))) {
            throw new BusinessException(OrderErrorCode.ORDER_NOT_FOUND);
        }
        ProductSkuIdentity product = productSkuIdentityReader.findById(order.productSkuId())
                .orElseThrow(() -> new BusinessException(OrderErrorCode.STATE_CONFLICT));
        return new CustomerOrderDetailView(
                order.orderNo(),
                product.skuCode(),
                order.countryCodeSnapshot(),
                order.serviceCodeSnapshot(),
                order.skuNameSnapshot(),
                order.salePrice(),
                order.currency(),
                order.status(),
                order.allocatedAt(),
                order.messageReceivedAt(),
                order.completedAt(),
                order.cancelledAt(),
                order.expiresAt(),
                order.createdAt(),
                order.updatedAt());
    }

    private static String normalizeOrderNo(String value) {
        if (value == null || value.isBlank()) {
            throw new BusinessException(OrderErrorCode.ORDER_NOT_FOUND);
        }
        String normalized = value.strip();
        if (normalized.length() > 64) {
            throw new BusinessException(OrderErrorCode.ORDER_NOT_FOUND);
        }
        return normalized.toUpperCase(Locale.ROOT);
    }
}
