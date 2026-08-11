package com.apistation.openapi.internal.application;

import java.util.List;

public record AdminApiClientPage(
        List<AdminApiClientItem> items,
        int page,
        int size,
        long totalElements,
        int totalPages) {

    public AdminApiClientPage {
        items = List.copyOf(items);
    }
}
