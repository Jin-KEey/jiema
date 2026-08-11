package com.apistation.openapi.internal.application;

public record AdminDisableApiClientCommand(
        Long operatorId,
        String clientId,
        long version,
        String reason,
        String clientIp,
        String traceId) {
}
