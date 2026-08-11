package com.apistation.provider.internal.infrastructure;

import com.apistation.provider.internal.domain.ProviderRecord;
import com.apistation.provider.internal.domain.ProviderRecordRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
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
    public Optional<ProviderRecord> findById(Long providerId) {
        return repository.findById(providerId);
    }

    @Override
    public List<ProviderRecord> findAllOrdered() {
        return List.copyOf(repository.findAllByOrderByPriorityAscIdAsc());
    }

    @Override
    public List<ProviderRecord> findAllForUpdate() {
        return List.copyOf(repository.findAllForUpdate());
    }

    @Override
    public ProviderRecord save(ProviderRecord provider) {
        return repository.saveAndFlush(provider);
    }

    @Override
    public void flush() {
        repository.flush();
    }
}
