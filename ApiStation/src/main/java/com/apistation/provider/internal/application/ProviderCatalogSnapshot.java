package com.apistation.provider.internal.application;

import com.apistation.provider.api.ProviderCatalogCountry;
import com.apistation.provider.api.ProviderCatalogServiceItem;

import java.util.List;

public record ProviderCatalogSnapshot(
        String providerCode,
        List<ProviderCatalogCountry> countries,
        List<ProviderCatalogServiceItem> services) {

    public ProviderCatalogSnapshot {
        countries = List.copyOf(countries);
        services = List.copyOf(services);
    }
}
