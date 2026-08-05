package com.apistation.order.internal.domain;

public enum OrderCancellationOutcome {
    CANCELLED,
    ALREADY_CANCELLED,
    VERSION_CONFLICT,
    STATUS_NOT_CANCELLABLE
}
