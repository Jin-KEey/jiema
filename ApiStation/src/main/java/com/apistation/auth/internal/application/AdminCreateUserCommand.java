package com.apistation.auth.internal.application;

public record AdminCreateUserCommand(
        Long operatorId,
        String username,
        String password,
        String nickname,
        String reason,
        String clientIp,
        String traceId) {
}
