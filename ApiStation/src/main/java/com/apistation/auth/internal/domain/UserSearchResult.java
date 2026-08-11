package com.apistation.auth.internal.domain;

import java.util.List;

public record UserSearchResult(
        List<User> items,
        long totalElements,
        int totalPages) {

    public UserSearchResult {
        items = List.copyOf(items);
    }
}
