package com.apistation.provider.internal.infrastructure;

import com.apistation.provider.internal.domain.ProviderRecord;
import com.apistation.provider.internal.domain.ProviderRecordRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
class ProviderRecordRepositoryAdapter implements ProviderRecordRepository {

    private final JpaProviderRecordRepository repository;

    ProviderRecordRepositoryAdapter(JpaProviderRecordRepository repository) {
        this.repository = repository;
    }

    @Override
    public Optional<ProviderRecord> findByProviderCode(String providerCode) {
        return repository.findByProviderCode(providerCode);
    }

    @Override
    public ProviderRecord save(ProviderRecord provider) {
        return repository.saveAndFlush(provider);
    }
}
