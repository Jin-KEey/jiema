package com.apistation.product.internal.application;

import com.apistation.product.internal.domain.Country;

public record CountryListItem(
        Long id,
        String countryCode,
        String dialCode,
        String nameCn,
        String nameEn,
        String iconUrl) {

    static CountryListItem from(Country country) {
        return new CountryListItem(
                country.id(),
                country.countryCode(),
                country.dialCode(),
                country.nameCn(),
                country.nameEn(),
                country.iconUrl());
    }
}
