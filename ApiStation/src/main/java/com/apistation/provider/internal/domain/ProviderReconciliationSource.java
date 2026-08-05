package com.apistation.provider.internal.domain;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public record ProviderReconciliationSource(
        String providerCode,
        String externalAllocationId,
        String status,
        BigDecimal cost,
        String currency,
        boolean hasSmsCode,
        LocalDateTime observedAt) {

    @Override
    public String toString() {
        return "ProviderReconciliationSource[providerCode=" + providerCode
                + ", externalAllocationId=***, status=" + status
                + ", cost=" + cost + ", currency=" + currency
                + ", hasSmsCode=" + hasSmsCode + ", observedAt=" + observedAt + "]";
    }
}
