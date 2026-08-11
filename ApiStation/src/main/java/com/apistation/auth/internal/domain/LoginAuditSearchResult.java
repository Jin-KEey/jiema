package com.apistation.auth.internal.domain;

import java.util.List;

public record LoginAuditSearchResult(
        List<LoginAudit> items,
        long totalElements,
        int totalPages) {

    public LoginAuditSearchResult {
        items = List.copyOf(items);
    }
}
