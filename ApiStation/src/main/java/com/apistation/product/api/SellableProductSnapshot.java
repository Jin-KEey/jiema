package com.apistation.product.api;

import java.math.BigDecimal;

public record SellableProductSnapshot(
        Long skuId,
        String skuCode,
        String countryCode,
        String countryName,
        String serviceCode,
        String serviceName,
        String operatorCode,
        BigDecimal salePrice,
        String currency,
        int validitySeconds,
        Integer dailyLimitPerUser,
        ProductType productType) {

    public SellableProductSnapshot(
            Long skuId, String skuCode, String countryCode, String countryName,
            String serviceCode, String serviceName, String operatorCode,
            BigDecimal salePrice, String currency, int validitySeconds,
            Integer dailyLimitPerUser) {
        this(skuId, skuCode, countryCode, countryName, serviceCode, serviceName,
                operatorCode, salePrice, currency, validitySeconds, dailyLimitPerUser,
                ProductType.VERIFICATION_CODE);
    }
}
