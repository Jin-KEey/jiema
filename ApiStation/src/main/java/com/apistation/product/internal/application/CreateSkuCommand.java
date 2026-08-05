package com.apistation.product.internal.application;

import com.apistation.product.api.SkuStatus;

import java.math.BigDecimal;

public record CreateSkuCommand(
        String skuCode,
        Long countryId,
        Long serviceId,
        String operatorCode,
        BigDecimal salePrice,
        String currency,
        Integer validitySeconds,
        Integer dailyLimitPerUser,
        int sortNo,
        SkuStatus status,
        Long operatorId,
        String clientIp,
        String traceId) {
}
