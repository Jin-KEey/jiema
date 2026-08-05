package com.apistation.openapi.internal.application;

import java.time.LocalDateTime;

public record ResetApiClientSecretCommand(
        Long userId,
        String clientId,
        long version,
        LocalDateTime expiresAt,
        String reason,
        String clientIp,
        String traceId) {
}

