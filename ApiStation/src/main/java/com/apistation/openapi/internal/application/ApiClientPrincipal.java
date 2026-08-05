package com.apistation.openapi.internal.application;

public record ApiClientPrincipal(
        Long apiClientId,
        Long userId,
        String clientId,
        int rateLimitPerMinute) {
}
