package com.apistation.product.internal.application;

import java.math.BigDecimal;

public record UpdateSkuCommand(
        Long skuId,
        String skuCode,
        Long countryId,
        Long serviceId,
        String operatorCode,
        BigDecimal salePrice,
        String currency,
        int validitySeconds,
        Integer dailyLimitPerUser,
        int sortNo,
        long version,
        String reason,
        Long operatorId,
        String clientIp,
        String traceId) {
}
