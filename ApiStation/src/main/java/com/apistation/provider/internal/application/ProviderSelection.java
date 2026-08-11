package com.apistation.provider.internal.application;

import java.util.Objects;

public record ProviderSelection(Long providerId, String providerCode) {

    public ProviderSelection {
        if (providerId == null || providerId <= 0) {
            throw new IllegalArgumentException("providerId must be positive");
        }
        Objects.requireNonNull(providerCode, "providerCode must not be null");
    }
}
