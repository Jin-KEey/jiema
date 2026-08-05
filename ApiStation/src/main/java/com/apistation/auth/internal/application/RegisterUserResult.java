package com.apistation.auth.internal.application;

import java.time.LocalDateTime;

public record RegisterUserResult(
        Long id,
        String username,
        String nickname,
        String status,
        LocalDateTime createdAt) {
}
