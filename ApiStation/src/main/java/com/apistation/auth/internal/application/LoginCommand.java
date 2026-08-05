package com.apistation.auth.internal.application;

public record LoginCommand(
        String username,
        String password) {
}
