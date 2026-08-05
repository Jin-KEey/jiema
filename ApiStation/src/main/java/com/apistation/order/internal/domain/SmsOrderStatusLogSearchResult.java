package com.apistation.order.internal.domain;

import java.util.List;

public record SmsOrderStatusLogSearchResult(
        List<SmsOrderStatusLog> items,
        long totalElements,
        int totalPages) {

    public SmsOrderStatusLogSearchResult {
        items = List.copyOf(items);
    }
}
