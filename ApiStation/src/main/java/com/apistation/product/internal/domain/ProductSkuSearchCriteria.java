package com.apistation.product.internal.domain;

import com.apistation.product.api.SkuStatus;

public record ProductSkuSearchCriteria(
        String keyword,
        SkuStatus status,
        Long countryId,
        Long serviceId) {
}
