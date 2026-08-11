package com.apistation.auth.internal.application;

public record AdminUpdateUserProfileCommand(
        Long operatorId,
        Long targetUserId,
        String nickname,
        long version,
        String reason,
        String clientIp,
        String traceId) {
}
