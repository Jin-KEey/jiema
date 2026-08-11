package com.apistation.provider.api;

import java.util.List;

public record CustomerSmsMessagePage(
        List<CustomerSmsMessageView> items,
        int page,
        int size,
        long totalElements,
        int totalPages) {

    public CustomerSmsMessagePage {
        items = List.copyOf(items);
    }
}
