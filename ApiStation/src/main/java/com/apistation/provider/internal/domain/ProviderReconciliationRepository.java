package com.apistation.provider.internal.domain;

import java.util.List;

public interface ProviderReconciliationRepository {

    List<ProviderReconciliationSource> findPending(String providerCode, int limit);
}
