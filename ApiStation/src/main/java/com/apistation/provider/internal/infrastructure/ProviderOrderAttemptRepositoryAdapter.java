package com.apistation.provider.internal.infrastructure;

import com.apistation.provider.internal.domain.ProviderOrderAttempt;
import com.apistation.provider.internal.domain.ProviderOrderAttemptRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
class ProviderOrderAttemptRepositoryAdapter implements ProviderOrderAttemptRepository {

    private final JpaProviderOrderAttemptRepository repository;

    ProviderOrderAttemptRepositoryAdapter(JpaProviderOrderAttemptRepository repository) {
        this.repository = repository;
    }

    @Override
    public Optional<ProviderOrderAttempt> findFirstByOrderIdForUpdate(Long orderId) {
        return repository.findFirstByOrderIdForUpdate(orderId);
    }

    @Override
    public ProviderOrderAttempt save(ProviderOrderAttempt attempt) {
        return repository.saveAndFlush(attempt);
    }
}
