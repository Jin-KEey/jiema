package com.apistation.provider.internal.application;

import java.util.List;

public record ProviderAdminSnapshot(
        String activeProviderCode,
        boolean routingPaused,
        List<ProviderAdminItem> providers) {

    public ProviderAdminSnapshot {
        providers = List.copyOf(providers);
    }
}
