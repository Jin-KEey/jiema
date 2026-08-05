package com.apistation.openapi.internal.application;

import com.apistation.openapi.api.ApiClientStatus;
import com.apistation.openapi.internal.domain.ApiClient;
import com.apistation.openapi.internal.domain.ApiClientIpWhitelistCodec;

import java.time.LocalDateTime;
import java.util.List;

public record ApiClientItem(
        Long id,
        String clientId,
        String clientName,
        int rateLimitPerMinute,
        ApiClientStatus status,
        LocalDateTime lastUsedAt,
        LocalDateTime expiresAt,
        LocalDateTime secretRotatedAt,
        List<String> ipWhitelist,
        long version,
        LocalDateTime createdAt,
        LocalDateTime updatedAt) {

    static ApiClientItem from(
            ApiClient client,
            LocalDateTime now,
            ApiClientIpWhitelistCodec ipWhitelistCodec) {
        return new ApiClientItem(
                client.id(),
                client.clientId(),
                client.clientName(),
                client.rateLimitPerMinute(),
                client.effectiveStatus(now),
                client.lastUsedAt(),
                client.expiresAt(),
                client.secretRotatedAt(),
                ipWhitelistCodec.decode(client.ipWhitelistJson()).entries(),
                client.version(),
                client.createdAt(),
                client.updatedAt());
    }
}
