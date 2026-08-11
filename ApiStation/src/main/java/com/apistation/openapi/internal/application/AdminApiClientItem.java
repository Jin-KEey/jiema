package com.apistation.openapi.internal.application;

import com.apistation.openapi.api.ApiClientStatus;
import com.apistation.openapi.internal.domain.ApiClient;
import com.apistation.openapi.internal.domain.ApiClientIpWhitelistCodec;

import java.time.LocalDateTime;
import java.util.List;

public record AdminApiClientItem(
        Long id,
        String clientId,
        Long userId,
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

    static AdminApiClientItem from(
            ApiClient client,
            LocalDateTime now,
            ApiClientIpWhitelistCodec ipWhitelistCodec) {
        return new AdminApiClientItem(
                client.id(),
                client.clientId(),
                client.userId(),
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
