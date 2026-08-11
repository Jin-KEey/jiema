package com.apistation.product.internal.application;

import com.apistation.product.api.SkuStatus;
import com.apistation.product.api.ProductType;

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
        ProductType productType,
        Long operatorId,
        String clientIp,
        String traceId) {

    public CreateSkuCommand(
            String skuCode, Long countryId, Long serviceId, String operatorCode,
            BigDecimal salePrice, String currency, Integer validitySeconds,
            Integer dailyLimitPerUser, int sortNo, SkuStatus status, Long operatorId,
            String clientIp, String traceId) {
        this(skuCode, countryId, serviceId, operatorCode, salePrice, currency,
                validitySeconds, dailyLimitPerUser, sortNo, status,
                ProductType.VERIFICATION_CODE, operatorId, clientIp, traceId);
    }
}
