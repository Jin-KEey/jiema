package com.apistation.product.internal.application;

public record UpdateCountryCommand(
        Long countryId,
        String countryCode,
        String dialCode,
        String nameCn,
        String nameEn,
        String iconUrl,
        int sortNo,
        long version,
        String reason,
        Long operatorId,
        String clientIp,
        String traceId) {
}
