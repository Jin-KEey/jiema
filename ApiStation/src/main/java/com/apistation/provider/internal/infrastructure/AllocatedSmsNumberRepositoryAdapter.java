package com.apistation.provider.internal.infrastructure;

import com.apistation.provider.internal.domain.AllocatedSmsNumber;
import com.apistation.provider.internal.domain.AllocatedSmsNumberRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
class AllocatedSmsNumberRepositoryAdapter implements AllocatedSmsNumberRepository {

    private final JpaAllocatedSmsNumberRepository repository;

    AllocatedSmsNumberRepositoryAdapter(JpaAllocatedSmsNumberRepository repository) {
        this.repository = repository;
    }

    @Override
    public Optional<AllocatedSmsNumber> findByOrderIdForUpdate(Long orderId) {
        return repository.findByOrderIdForUpdate(orderId);
    }

    @Override
    public AllocatedSmsNumber save(AllocatedSmsNumber number) {
        return repository.saveAndFlush(number);
    }
}
