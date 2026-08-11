package com.apistation.auth.internal.application;

import java.util.List;

public record AdminUserLoginAuditPage(
        List<AdminUserLoginAuditItem> items,
        int page,
        int size,
        long totalElements,
        int totalPages) {

    public AdminUserLoginAuditPage {
        items = List.copyOf(items);
    }
}
