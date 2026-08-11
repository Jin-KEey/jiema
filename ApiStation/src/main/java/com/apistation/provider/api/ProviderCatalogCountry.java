package com.apistation.provider.api;

/** Sanitized country entry returned by a supplier catalog. */
public record ProviderCatalogCountry(
        long externalCountryId,
        String externalCountryCode,
        String nameEn,
        String nameCn,
        String callingCode) {
}
