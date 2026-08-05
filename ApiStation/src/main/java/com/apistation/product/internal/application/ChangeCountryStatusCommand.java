package com.apistation.product.internal.application;

import com.apistation.product.api.CountryStatus;

public record ChangeCountryStatusCommand(
        Long countryId,
        CountryStatus targetStatus,
        long version,
        String reason,
        Long operatorId,
        String clientIp,
        String traceId) {
}
