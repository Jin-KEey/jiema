package com.apistation.provider.internal.application;

import java.util.List;

public record ProviderReconciliationReport(
        List<ProviderReconciliationItem> localPending,
        List<ProviderReconciliationItem> upstreamHistory) {

    public ProviderReconciliationReport {
        localPending = List.copyOf(localPending);
        upstreamHistory = List.copyOf(upstreamHistory);
    }
}
