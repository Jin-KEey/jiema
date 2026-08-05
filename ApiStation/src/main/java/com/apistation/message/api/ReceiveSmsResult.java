package com.apistation.message.api;

import java.util.Objects;

public record ReceiveSmsResult(
        String orderNo,
        String externalMessageId,
        boolean accepted,
        boolean replayed,
        boolean orderCompletedNow) {

    public ReceiveSmsResult {
        orderNo = Objects.requireNonNull(orderNo, "orderNo must not be null");
        externalMessageId = Objects.requireNonNull(
                externalMessageId, "externalMessageId must not be null");
    }
}
