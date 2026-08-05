package com.apistation.order.internal.application;

import java.util.List;

public record AdminOrderStatusHistoryPage(
        String orderNo,
        List<AdminOrderStatusHistoryItem> items,
        int page,
        int size,
        long totalElements,
        int totalPages) {

    public AdminOrderStatusHistoryPage {
        items = List.copyOf(items);
    }
}
