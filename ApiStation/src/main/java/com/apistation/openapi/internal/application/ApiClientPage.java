package com.apistation.openapi.internal.application;

import java.util.List;

public record ApiClientPage(
        List<ApiClientItem> items,
        int page,
        int size,
        long totalElements,
        int totalPages) {

    public ApiClientPage {
        items = List.copyOf(items);
    }
}

