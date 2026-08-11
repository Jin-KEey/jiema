package com.apistation.provider.internal.application;

public record ProviderStatusChangeCommand(
        String providerCode,
        String status,
        long version,
        String reason) {
}
