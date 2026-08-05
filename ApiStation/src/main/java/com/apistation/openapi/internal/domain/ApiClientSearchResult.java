package com.apistation.openapi.internal.domain;

import java.util.List;

public record ApiClientSearchResult(List<ApiClient> items, long totalElements, int totalPages) {

    public ApiClientSearchResult {
        items = List.copyOf(items);
    }
}
