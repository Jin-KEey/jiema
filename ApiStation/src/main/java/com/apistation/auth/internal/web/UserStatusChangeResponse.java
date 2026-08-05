package com.apistation.auth.internal.web;

import com.apistation.auth.internal.application.ChangeUserStatusResult;

public record UserStatusChangeResponse(
        Long userId,
        String username,
        String previousStatus,
        String currentStatus) {

    static UserStatusChangeResponse from(ChangeUserStatusResult result) {
        return new UserStatusChangeResponse(
                result.userId(),
                result.username(),
                result.previousStatus(),
                result.currentStatus());
    }
}
