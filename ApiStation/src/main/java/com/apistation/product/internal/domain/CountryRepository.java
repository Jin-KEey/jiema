package com.apistation.product.internal.domain;

import java.util.List;
import java.util.Optional;

public interface CountryRepository {

    boolean existsByCountryCode(String countryCode);

    Optional<Country> findById(Long countryId);

    Country save(Country country);

    CountrySearchResult search(CountrySearchCriteria criteria, int page, int size);

    List<Country> findActive();

    boolean hasSkuReferences(Long countryId);
}
