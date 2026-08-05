package com.apistation.message.api;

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

    @Override
    public String toString() {
        return "CustomerSmsMessagePage[items=***, page=" + page
                + ", size=" + size + ", totalElements=" + totalElements
                + ", totalPages=" + totalPages + "]";
    }
}
