package com.apistation.auth.internal.application;

import java.util.List;

public record OperationAuditPage(
        List<OperationAuditItem> items,
        int page,
        int size,
        long totalElements,
        int totalPages) {

    public OperationAuditPage {
        items = List.copyOf(items);
    }
}
