package com.apistation.provider.internal.application;

import java.time.LocalDateTime;

public record ProviderAdminItem(
        Long id,
        String providerCode,
        String providerName,
        String providerType,
        int priority,
        String status,
        String healthStatus,
        boolean runtimeAvailable,
        boolean selectedForNewOrders,
        long version,
        LocalDateTime createdAt,
        LocalDateTime updatedAt) {
}
