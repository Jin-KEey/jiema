package com.apistation.product.internal.application;

public record DeleteCountryCommand(
        Long countryId,
        long version,
        String reason,
        Long operatorId,
        String clientIp,
        String traceId) {
}
