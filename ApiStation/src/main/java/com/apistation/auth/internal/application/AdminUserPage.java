package com.apistation.auth.internal.application;

import java.util.List;

public record AdminUserPage(
        List<AdminUserItem> items,
        int page,
        int size,
        long totalElements,
        int totalPages) {

    public AdminUserPage {
        items = List.copyOf(items);
    }
}
