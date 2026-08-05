package com.apistation.product.internal.application;

import java.util.List;

public record CountryPage(
        List<CountryItem> items,
        int page,
        int size,
        long totalElements,
        int totalPages) {

    public CountryPage {
        items = List.copyOf(items);
    }
}
