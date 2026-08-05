package com.apistation.order.internal.application;

import com.apistation.order.api.OrderStatus;
import com.apistation.order.internal.domain.OrderOperatorType;
import com.apistation.order.internal.domain.SmsOrderStatusLog;

import java.time.LocalDateTime;

public record OrderStatusHistoryItem(
        OrderStatus fromStatus,
        OrderStatus toStatus,
        String reasonCode,
        String reasonMessage,
        OrderOperatorType operatorType,
        LocalDateTime createdAt) {

    static OrderStatusHistoryItem from(SmsOrderStatusLog history) {
        return new OrderStatusHistoryItem(
                history.fromStatus(),
                history.toStatus(),
                history.reasonCode(),
                safeReasonMessage(history),
                history.operatorType(),
                history.createdAt());
    }

    private static String safeReasonMessage(SmsOrderStatusLog history) {
        if ("ORDER_CREATED".equals(history.reasonCode())) {
            return "用户创建订单";
        }
        if ("USER_CANCELLED".equals(history.reasonCode())) {
            return history.reasonMessage();
        }
        return null;
    }
}
