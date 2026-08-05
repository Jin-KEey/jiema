package com.apistation.product.internal.application;

import com.apistation.product.internal.domain.Country;
import com.apistation.product.api.CountryStatus;

import java.time.LocalDateTime;

public record CountryItem(
        Long id,
        String countryCode,
        String dialCode,
        String nameCn,
        String nameEn,
        String iconUrl,
        int sortNo,
        CountryStatus status,
        long version,
        LocalDateTime createdAt,
        LocalDateTime updatedAt) {

    static CountryItem from(Country country) {
        return new CountryItem(
                country.id(),
                country.countryCode(),
                country.dialCode(),
                country.nameCn(),
                country.nameEn(),
                country.iconUrl(),
                country.sortNo(),
                country.status(),
                country.version(),
                country.createdAt(),
                country.updatedAt());
    }
}
