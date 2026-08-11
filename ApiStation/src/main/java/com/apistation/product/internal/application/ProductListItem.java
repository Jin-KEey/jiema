package com.apistation.product.internal.application;

import com.apistation.product.internal.domain.ProductSku;
import com.apistation.product.api.ProductType;

import java.math.BigDecimal;

public record ProductListItem(
        Long id,
        String skuCode,
        Long countryId,
        String countryCode,
        String countryName,
        Long serviceId,
        String serviceCode,
        String serviceName,
        String operatorCode,
        BigDecimal salePrice,
        String currency,
        int validitySeconds,
        Integer dailyLimitPerUser,
        ProductType productType) {

    static ProductListItem from(ProductSku sku) {
        return new ProductListItem(
                sku.id(),
                sku.skuCode(),
                sku.country().id(),
                sku.country().countryCode(),
                sku.country().nameCn(),
                sku.serviceProject().id(),
                sku.serviceProject().serviceCode(),
                sku.serviceProject().serviceName(),
                sku.operatorCode(),
                sku.salePrice(),
                sku.currency(),
                sku.validitySeconds(),
                sku.dailyLimitPerUser(),
                sku.productType());
    }
}
