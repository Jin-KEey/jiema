package com.apistation.order.internal.application;

import java.util.List;

public record OrderStatusHistoryPage(
        String orderNo,
        List<OrderStatusHistoryItem> items,
        int page,
        int size,
        long totalElements,
        int totalPages) {

    public OrderStatusHistoryPage {
        items = List.copyOf(items);
    }
}
