package com.apistation.openapi.internal.application;

public record OpenApiRequestLogCommand(
        String requestId,
        Long apiClientId,
        Long userId,
        String httpMethod,
        String requestPath,
        String clientIp,
        int httpStatus,
        String businessCode,
        boolean success,
        long durationMillis,
        String requestHash) {
}
