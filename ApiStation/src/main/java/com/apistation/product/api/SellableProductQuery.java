package com.apistation.product.api;

public record SellableProductQuery(
        String countryCode,
        String serviceCode,
        String operatorCode,
        String currency,
        int page,
        int size) {
}
