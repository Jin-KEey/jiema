package com.apistation.auth.internal.application;

public record LoginMetadata(
        String clientIp,
        String userAgent,
        String traceId) {
}
