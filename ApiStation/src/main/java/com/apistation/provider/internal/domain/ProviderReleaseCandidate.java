package com.apistation.provider.internal.domain;

import com.apistation.provider.api.SmsProductMode;

import java.util.Objects;

public record ProviderReleaseCandidate(
        long numberId,
        String orderNo,
        String externalAllocationId,
        String providerCode,
        SmsProductMode productType) {

    public ProviderReleaseCandidate {
        if (numberId <= 0) {
            throw new IllegalArgumentException("numberId must be positive");
        }
        orderNo = requireText(orderNo, "orderNo");
        externalAllocationId = requireText(externalAllocationId, "externalAllocationId");
        providerCode = requireText(providerCode, "providerCode");
        productType = Objects.requireNonNull(productType, "productType must not be null");
    }

    public ProviderReleaseCandidate(
            long numberId, String orderNo, String externalAllocationId, String providerCode) {
        this(numberId, orderNo, externalAllocationId, providerCode,
                SmsProductMode.VERIFICATION_CODE);
    }

    @Override
    public String toString() {
        return "ProviderReleaseCandidate[numberId=" + numberId
                + ", orderNo=***, externalAllocationId=***, providerCode=" + providerCode + "]";
    }

    private static String requireText(String value, String field) {
        Objects.requireNonNull(value, field + " must not be null");
        String normalized = value.strip();
        if (normalized.isEmpty()) {
            throw new IllegalArgumentException(field + " must not be blank");
        }
        return normalized;
    }
}
