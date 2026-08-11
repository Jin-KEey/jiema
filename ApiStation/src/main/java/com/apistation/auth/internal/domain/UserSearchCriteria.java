package com.apistation.auth.internal.domain;

import java.time.LocalDateTime;

public record UserSearchCriteria(
        String keyword,
        User.UserStatus status,
        LocalDateTime createdFrom,
        LocalDateTime createdTo) {
}
