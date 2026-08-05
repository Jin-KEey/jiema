package com.apistation.product.internal.application;

import java.util.List;

public record SkuPage(
        List<SkuItem> items,
        int page,
        int size,
        long totalElements,
        int totalPages) {

    public SkuPage {
        items = List.copyOf(items);
    }
}
