package com.apistation.openapi.internal.application;

import com.apistation.openapi.internal.domain.ProtectedApiClientSecret;
import com.apistation.openapi.internal.domain.ApiClientIpWhitelist;

record ApiClientAuthenticationMaterial(
        Long apiClientId,
        Long userId,
        String clientId,
        long version,
        int rateLimitPerMinute,
        ApiClientIpWhitelist ipWhitelist,
        ProtectedApiClientSecret protectedSecret) {
}
