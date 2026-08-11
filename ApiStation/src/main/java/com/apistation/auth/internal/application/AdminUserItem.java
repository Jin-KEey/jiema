package com.apistation.auth.internal.application;

import com.apistation.auth.internal.domain.User;

import java.time.LocalDateTime;
import java.util.Set;

public record AdminUserItem(
        Long id,
        String username,
        String nickname,
        String userType,
        String status,
        String realNameStatus,
        Set<String> roles,
        int loginFailedCount,
        LocalDateTime lockedUntil,
        LocalDateTime lastLoginAt,
        String lastLoginIp,
        long version,
        LocalDateTime createdAt,
        LocalDateTime updatedAt) {

    public AdminUserItem {
        roles = Set.copyOf(roles);
    }

    public static AdminUserItem from(User user, Set<String> roles) {
        return new AdminUserItem(
                user.id(),
                user.username(),
                user.nickname(),
                user.userType().name(),
                user.status().name(),
                user.realNameStatus().name(),
                roles,
                user.loginFailedCount(),
                user.lockedUntil(),
                user.lastLoginAt(),
                user.lastLoginIp(),
                user.version(),
                user.createdAt(),
                user.updatedAt());
    }
}
