package com.apistation.order.internal.application;

public record CancelOrderResult(
        OrderView order,
        boolean cancelledNow) {
}
