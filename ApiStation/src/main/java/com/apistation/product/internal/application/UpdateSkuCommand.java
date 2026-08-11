package com.apistation.product.internal.application;

import com.apistation.product.api.ProductType;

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
        ProductType productType,
        Long operatorId,
        String clientIp,
        String traceId) {

    public UpdateSkuCommand(
            Long skuId, String skuCode, Long countryId, Long serviceId,
            String operatorCode, BigDecimal salePrice, String currency,
            int validitySeconds, Integer dailyLimitPerUser, int sortNo,
            long version, String reason, Long operatorId, String clientIp, String traceId) {
        this(skuId, skuCode, countryId, serviceId, operatorCode, salePrice, currency,
                validitySeconds, dailyLimitPerUser, sortNo, version, reason,
                ProductType.VERIFICATION_CODE, operatorId, clientIp, traceId);
    }
}
