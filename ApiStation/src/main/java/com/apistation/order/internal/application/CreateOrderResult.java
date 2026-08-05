package com.apistation.order.internal.application;

public record CreateOrderResult(OrderItem order, boolean created) {
}
