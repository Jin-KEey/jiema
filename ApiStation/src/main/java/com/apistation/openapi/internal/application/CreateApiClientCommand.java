package com.apistation.openapi.internal.application;

import java.time.LocalDateTime;

public record CreateApiClientCommand(
        Long userId,
        String clientName,
        Integer rateLimitPerMinute,
        LocalDateTime expiresAt,
        String clientIp,
        String traceId) {
}

