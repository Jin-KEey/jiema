package com.apistation.provider.internal.domain;

import java.util.List;
import java.util.Optional;

public interface ProviderProductMappingRepository {

    List<ProviderProductMapping> findActiveByProviderAndSku(Long providerId, Long productSkuId);

    default List<ProviderProductMapping> findActiveBySku(Long productSkuId) {
        return List.of();
    }

    default List<ProviderProductMapping> findByProductSkuId(Long productSkuId) {
        return List.of();
    }

    default Optional<ProviderProductMapping> findById(Long mappingId) {
        return Optional.empty();
    }

    default boolean existsByProviderSkuAndExternalCode(
            Long providerId, Long productSkuId, String externalProductCode, Long excludingId) {
        return false;
    }

    default ProviderProductMapping save(ProviderProductMapping mapping) {
        throw new UnsupportedOperationException("save is not supported by this repository");
    }
}
