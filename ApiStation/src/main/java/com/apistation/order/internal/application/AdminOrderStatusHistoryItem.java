package com.apistation.order.internal.application;

import com.apistation.order.api.OrderStatus;
import com.apistation.order.internal.domain.OrderOperatorType;
import com.apistation.order.internal.domain.SmsOrderStatusLog;

import java.time.LocalDateTime;

public record AdminOrderStatusHistoryItem(
        OrderStatus fromStatus,
        OrderStatus toStatus,
        String reasonCode,
        String reasonMessage,
        OrderOperatorType operatorType,
        Long operatorId,
        String traceId,
        LocalDateTime createdAt) {

    static AdminOrderStatusHistoryItem from(SmsOrderStatusLog history) {
        return new AdminOrderStatusHistoryItem(
                history.fromStatus(),
                history.toStatus(),
                history.reasonCode(),
                history.reasonMessage(),
                history.operatorType(),
                history.operatorId(),
                history.traceId(),
                history.createdAt());
    }
}
