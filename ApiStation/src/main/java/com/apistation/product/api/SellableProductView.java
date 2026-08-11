package com.apistation.product.api;

import java.math.BigDecimal;

/** Public catalog view; database identifiers and internal status are intentionally absent. */
public record SellableProductView(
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
}
