package com.apistation.product.internal.application;

import com.apistation.product.api.CountryStatus;

public record CreateCountryCommand(
        String countryCode,
        String dialCode,
        String nameCn,
        String nameEn,
        String iconUrl,
        int sortNo,
        CountryStatus status,
        Long operatorId,
        String clientIp,
        String traceId) {
}
