package com.apistation.product.internal.domain;

import java.util.List;
import java.util.Optional;

public interface CountryRepository {

    boolean existsByCountryCode(String countryCode);

    Optional<Country> findById(Long countryId);

    Optional<Country> findByIdIncludingDeleted(Long countryId);

    Country save(Country country);

    void deletePermanently(Country country);

    CountrySearchResult search(CountrySearchCriteria criteria, int page, int size);

    CountrySearchResult searchDeleted(CountrySearchCriteria criteria, int page, int size);

    List<Country> findActive();

    boolean hasSkuReferences(Long countryId);
}
