package com.apistation.product.internal.domain;

public record SkuDependencyImpact(
        int providerMappings,
        int routeRules) {

    public SkuDependencyImpact {
        if (providerMappings < 0 || routeRules < 0) {
            throw new IllegalArgumentException("dependency counts must not be negative");
        }
    }
}
