package com.apistation.openapi.internal.application;

public record DisableApiClientCommand(
        Long userId,
        String clientId,
        long version,
        String reason,
        String clientIp,
        String traceId) {
}

