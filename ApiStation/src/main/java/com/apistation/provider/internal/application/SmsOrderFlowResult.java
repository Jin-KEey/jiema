package com.apistation.provider.internal.application;

import com.apistation.order.api.OrderStatus;

public record SmsOrderFlowResult(
        String orderNo,
        OrderStatus orderStatus,
        SmsOrderFlowOutcome outcome,
        int messagesProcessed) {
}
