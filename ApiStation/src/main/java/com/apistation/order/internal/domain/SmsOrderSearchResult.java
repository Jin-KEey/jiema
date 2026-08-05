package com.apistation.order.internal.domain;

import java.util.List;

public record SmsOrderSearchResult(
        List<SmsOrder> items,
        long totalElements,
        int totalPages) {

    public SmsOrderSearchResult {
        items = List.copyOf(items);
    }
}
