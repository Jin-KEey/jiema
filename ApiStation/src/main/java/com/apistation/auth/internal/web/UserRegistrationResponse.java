package com.apistation.auth.internal.web;

import com.apistation.auth.internal.application.RegisterUserResult;

import java.time.LocalDateTime;

public record UserRegistrationResponse(
        Long id,
        String username,
        String nickname,
        String status,
        LocalDateTime createdAt) {

    static UserRegistrationResponse from(RegisterUserResult result) {
        return new UserRegistrationResponse(
                result.id(),
                result.username(),
                result.nickname(),
                result.status(),
                result.createdAt());
    }
}
