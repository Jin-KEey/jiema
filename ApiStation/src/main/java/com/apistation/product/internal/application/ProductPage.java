package com.apistation.product.internal.application;

import java.util.List;

public record ProductPage(
        List<ProductListItem> items,
        int page,
        int size,
        long totalElements,
        int totalPages) {

    public ProductPage {
        items = List.copyOf(items);
    }
}
