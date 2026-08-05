package com.apistation.product.api;

import java.util.List;

public record SellableProductPage(
        List<SellableProductView> items,
        int page,
        int size,
        long totalElements,
        int totalPages) {

    public SellableProductPage {
        items = List.copyOf(items);
    }
}
