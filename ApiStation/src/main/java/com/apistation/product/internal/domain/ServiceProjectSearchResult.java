package com.apistation.product.internal.domain;

import java.util.List;

public record ServiceProjectSearchResult(List<ServiceProject> items, long totalElements, int totalPages) {

    public ServiceProjectSearchResult {
        items = List.copyOf(items);
    }
}
