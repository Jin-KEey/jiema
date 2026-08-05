package com.apistation.provider.internal.infrastructure;

import com.apistation.provider.internal.domain.ProviderProductMapping;
import com.apistation.provider.internal.domain.ProviderProductMappingRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
class ProviderProductMappingRepositoryAdapter implements ProviderProductMappingRepository {

    private final JpaProviderProductMappingRepository repository;

    ProviderProductMappingRepositoryAdapter(JpaProviderProductMappingRepository repository) {
        this.repository = repository;
    }

    @Override
    public List<ProviderProductMapping> findActiveByProviderAndSku(
            Long providerId,
            Long productSkuId) {
        return List.copyOf(repository.findActiveByProviderAndSku(providerId, productSkuId));
    }
}
