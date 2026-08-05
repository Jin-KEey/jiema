package com.apistation.product.internal.application;

import com.apistation.product.api.SkuStatus;

public record SkuQuery(
        String keyword,
        SkuStatus status,
        Long countryId,
        Long serviceId,
        int page,
        int size) {
}
