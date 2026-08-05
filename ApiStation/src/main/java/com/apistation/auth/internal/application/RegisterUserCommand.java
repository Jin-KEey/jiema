package com.apistation.auth.internal.application;

public record RegisterUserCommand(
        String username,
        String password,
        String nickname) {
}
