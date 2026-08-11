package com.apistation.provider.internal.domain;

import java.util.List;
import java.util.Optional;

public interface ProviderRecordRepository {

    Optional<ProviderRecord> findByProviderCode(String providerCode);

    Optional<ProviderRecord> findById(Long providerId);

    List<ProviderRecord> findAllOrdered();

    List<ProviderRecord> findAllForUpdate();

    ProviderRecord save(ProviderRecord provider);

    void flush();
}
