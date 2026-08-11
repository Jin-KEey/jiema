package com.apistation.provider.api;

import java.math.BigDecimal;

/** Sanitized service entry returned by a supplier catalog. */
public record ProviderCatalogServiceItem(
        String externalServiceId,
        String serviceName,
        String providerName,
        BigDecimal providerCost) {
}
