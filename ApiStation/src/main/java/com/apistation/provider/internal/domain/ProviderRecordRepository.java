package com.apistation.provider.internal.domain;

import java.util.Optional;

public interface ProviderRecordRepository {

    Optional<ProviderRecord> findByProviderCode(String providerCode);

    ProviderRecord save(ProviderRecord provider);
}
