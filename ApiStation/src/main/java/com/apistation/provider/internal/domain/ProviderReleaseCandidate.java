package com.apistation.provider.internal.domain;

import java.util.Objects;

public record ProviderReleaseCandidate(
        long numberId,
        String orderNo,
        String externalAllocationId,
        String providerCode) {

    public ProviderReleaseCandidate {
        if (numberId <= 0) {
            throw new IllegalArgumentException("numberId must be positive");
        }
        orderNo = requireText(orderNo, "orderNo");
        externalAllocationId = requireText(externalAllocationId, "externalAllocationId");
        providerCode = requireText(providerCode, "providerCode");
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
