package com.apistation.provider.internal.domain;

import java.util.Objects;

public record ProviderFlowCandidate(String orderNo) {

    public ProviderFlowCandidate {
        Objects.requireNonNull(orderNo, "orderNo must not be null");
    }
}
