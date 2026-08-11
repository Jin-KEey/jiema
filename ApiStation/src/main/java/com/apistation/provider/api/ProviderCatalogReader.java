package com.apistation.provider.api;

import java.util.List;

/** Optional read-only supplier catalog capability used by the admin product workspace. */
public interface ProviderCatalogReader {

    String providerCode();

    List<ProviderCatalogCountry> catalogCountries() throws SmsProviderException;

    List<ProviderCatalogServiceItem> catalogServices(
            String country, String service, String language) throws SmsProviderException;
}
