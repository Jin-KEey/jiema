package com.apistation.order.api;

public enum OrderStatus {
    CREATED,
    ALLOCATING,
    NUMBER_ALLOCATED,
    WAITING_MESSAGE,
    MESSAGE_RECEIVED,
    COMPLETED,
    CANCELLED,
    EXPIRED,
    FAILED,
    REFUNDED
}
