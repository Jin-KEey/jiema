package com.apistation.product.internal.domain;

public record SellableProductSearchCriteria(
        String countryCode,
        String serviceCode,
        String operatorCode,
        String currency) {
}
