package com.apistation.product.internal.domain;

import java.util.List;

public record ProductSkuSearchResult(List<ProductSku> items, long totalElements, int totalPages) {

    public ProductSkuSearchResult {
        items = List.copyOf(items);
    }
}
