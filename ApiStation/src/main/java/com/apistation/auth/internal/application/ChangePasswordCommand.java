package com.apistation.auth.internal.application;

import java.util.Objects;

public record ChangePasswordCommand(
        Long userId,
        String currentPassword,
        String newPassword) {

    public ChangePasswordCommand {
        Objects.requireNonNull(userId, "userId must not be null");
        Objects.requireNonNull(currentPassword, "currentPassword must not be null");
        Objects.requireNonNull(newPassword, "newPassword must not be null");
    }
}
