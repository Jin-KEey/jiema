package com.apistation.provider.internal.application;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public record ProviderMappingItem(
        Long id,
        Long providerId,
        String providerCode,
        String providerName,
        Long productSkuId,
        String externalProductCode,
        String externalProductUid,
        BigDecimal providerCost,
        String currency,
        int routePriority,
        String status,
        long version,
        LocalDateTime lastSyncAt,
        LocalDateTime updatedAt) {
}
