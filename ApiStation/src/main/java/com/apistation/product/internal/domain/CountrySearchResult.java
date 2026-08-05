package com.apistation.product.internal.domain;

import java.util.List;

public record CountrySearchResult(List<Country> items, long totalElements, int totalPages) {

    public CountrySearchResult {
        items = List.copyOf(items);
    }
}
