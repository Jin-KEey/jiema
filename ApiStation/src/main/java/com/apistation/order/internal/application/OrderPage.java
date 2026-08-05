package com.apistation.order.internal.application;

import java.util.List;

public record OrderPage(
        List<OrderView> items,
        int page,
        int size,
        long totalElements,
        int totalPages) {

    public OrderPage {
        items = List.copyOf(items);
    }
}
