package com.apistation.product.internal.application;

import com.apistation.product.api.SkuStatus;
import com.apistation.product.api.ProductType;
import com.apistation.product.internal.domain.ProductSku;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public record SkuItem(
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
        int sortNo,
        SkuStatus status,
        long version,
        LocalDateTime createdAt,
        LocalDateTime updatedAt,
        ProductType productType) {

    static SkuItem from(ProductSku sku) {
        return new SkuItem(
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
                sku.sortNo(),
                sku.status(),
                sku.version(),
                sku.createdAt(),
                sku.updatedAt(),
                sku.productType());
    }
}
