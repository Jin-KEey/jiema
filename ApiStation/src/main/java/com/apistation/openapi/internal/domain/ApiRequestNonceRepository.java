package com.apistation.openapi.internal.domain;

import java.time.LocalDateTime;

public interface ApiRequestNonceRepository {

    ApiRequestNonceReservation reserve(
            Long apiClientId,
            Long userId,
            String clientId,
            long clientVersion,
            String nonce,
            String requestHash,
            LocalDateTime now,
            LocalDateTime expiresAt);

    void markClientUsed(
            Long apiClientId,
            Long userId,
            String clientId,
            long clientVersion,
            LocalDateTime now);

    int cleanupExpired(LocalDateTime now, int batchSize);
}
