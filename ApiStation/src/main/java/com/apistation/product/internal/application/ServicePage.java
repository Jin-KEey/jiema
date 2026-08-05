package com.apistation.product.internal.application;

import java.util.List;

public record ServicePage(
        List<ServiceItem> items,
        int page,
        int size,
        long totalElements,
        int totalPages) {

    public ServicePage {
        items = List.copyOf(items);
    }
}
