package com.apistation.provider.internal.infrastructure;

import com.apistation.provider.internal.domain.ProviderProductMapping;
import com.apistation.provider.internal.domain.ProviderProductMappingRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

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

    @Override
    public List<ProviderProductMapping> findActiveBySku(Long productSkuId) {
        return List.copyOf(repository.findActiveBySku(productSkuId));
    }

    @Override
    public List<ProviderProductMapping> findByProductSkuId(Long productSkuId) {
        return List.copyOf(repository.findByProductSkuIdOrderByRoutePriorityAscIdAsc(productSkuId));
    }

    @Override
    public Optional<ProviderProductMapping> findById(Long mappingId) {
        return repository.findById(mappingId);
    }

    @Override
    public boolean existsByProviderSkuAndExternalCode(
            Long providerId, Long productSkuId, String externalProductCode, Long excludingId) {
        return repository.existsByProviderSkuAndExternalCode(
                providerId, productSkuId, externalProductCode, excludingId);
    }

    @Override
    public ProviderProductMapping save(ProviderProductMapping mapping) {
        return repository.saveAndFlush(mapping);
    }
}
