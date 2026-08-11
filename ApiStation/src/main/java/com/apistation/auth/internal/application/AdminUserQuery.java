package com.apistation.auth.internal.application;

import java.time.LocalDateTime;

public record AdminUserQuery(
        String keyword,
        AdminUserStatusFilter status,
        LocalDateTime createdFrom,
        LocalDateTime createdTo,
        int page,
        int size) {
}
