package com.apistation.provider.internal.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Locale;
import java.util.Objects;

public record ProviderMappingSnapshot(
        Long mappingId,
        String externalProductCode,
        String externalProductUid,
        BigDecimal quotedCost,
        String currency) {

    public ProviderMappingSnapshot {
        if (mappingId != null && mappingId <= 0) {
            throw new IllegalArgumentException("mappingId must be positive");
        }
        externalProductCode = requireText(externalProductCode, 128, "externalProductCode");
        externalProductUid = optionalText(externalProductUid, 128, "externalProductUid");
        quotedCost = money(quotedCost);
        currency = requireText(currency, 3, "currency").toUpperCase(Locale.ROOT);
        if (!currency.matches("[A-Z]{3}")) {
            throw new IllegalArgumentException("currency is invalid");
        }
    }

    public static ProviderMappingSnapshot mock(long productSkuId) {
        if (productSkuId <= 0) {
            throw new IllegalArgumentException("productSkuId must be positive");
        }
        return new ProviderMappingSnapshot(
                null, "MOCK-SKU-" + productSkuId, null, new BigDecimal("0.0000"), "CNY");
    }

    public ProviderMappingSnapshot(
            Long mappingId,
            String externalProductCode,
            BigDecimal quotedCost,
            String currency) {
        this(mappingId, externalProductCode, null, quotedCost, currency);
    }

    private static BigDecimal money(BigDecimal value) {
        Objects.requireNonNull(value, "quotedCost must not be null");
        try {
            BigDecimal normalized = value.setScale(4, RoundingMode.UNNECESSARY);
            if (normalized.signum() < 0 || normalized.precision() - normalized.scale() > 15) {
                throw new IllegalArgumentException("quotedCost is outside DECIMAL(19,4)");
            }
            return normalized;
        } catch (ArithmeticException exception) {
            throw new IllegalArgumentException("quotedCost supports at most four decimal places");
        }
    }

    private static String requireText(String value, int maxLength, String field) {
        Objects.requireNonNull(value, field + " must not be null");
        String normalized = value.strip();
        if (normalized.isEmpty() || normalized.length() > maxLength
                || normalized.chars().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException(field + " is invalid");
        }
        return normalized;
    }

    private static String optionalText(String value, int maxLength, String field) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return requireText(value, maxLength, field);
    }
}
