package com.apistation.auth.internal.application;

public record ChangeUserStatusResult(
        Long userId,
        String username,
        String previousStatus,
        String currentStatus) {
}
