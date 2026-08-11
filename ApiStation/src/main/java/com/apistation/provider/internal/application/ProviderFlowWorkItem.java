package com.apistation.provider.internal.application;

import com.apistation.order.api.ProviderOrderContext;

import java.time.LocalDateTime;
import java.math.BigDecimal;

record ProviderFlowWorkItem(
        ProviderOrderContext order,
        String attemptNo,
        String requestId,
        String externalProductCode,
        String externalProductUid,
        BigDecimal quotedCost,
        String currency,
        String externalAllocationId,
        LocalDateTime allocatedAt) {

    boolean hasAllocation() {
        return externalAllocationId != null;
    }
}
