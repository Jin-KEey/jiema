package com.apistation.auth.internal.domain;

import java.util.List;

public record OperationAuditSearchResult(
        List<OperationAudit> items,
        long totalElements,
        int totalPages) {

    public OperationAuditSearchResult {
        items = List.copyOf(items);
    }
}
