package com.apistation.auth.internal.application;

public record AdminResetUserPasswordCommand(
        Long operatorId,
        Long targetUserId,
        String newPassword,
        long version,
        String reason,
        String clientIp,
        String traceId) {
}
