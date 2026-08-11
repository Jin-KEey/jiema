package com.apistation.provider.internal.domain;

import java.util.Objects;

public record ProviderFlowCandidate(String orderNo, Long productSkuId, Long assignedProviderId) {

    public ProviderFlowCandidate {
        Objects.requireNonNull(orderNo, "orderNo must not be null");
        if (productSkuId == null || productSkuId <= 0) {
            throw new IllegalArgumentException("productSkuId must be positive");
        }
        if (assignedProviderId != null && assignedProviderId <= 0) {
            throw new IllegalArgumentException("assignedProviderId must be positive");
        }
    }
}
