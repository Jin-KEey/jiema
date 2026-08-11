package com.apistation.provider.internal.application;

import com.apistation.provider.internal.domain.ProviderMappingSnapshot;
import com.apistation.provider.internal.domain.ProviderProductMapping;
import com.apistation.provider.internal.domain.ProviderProductMappingRepository;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
public class ProviderProductMappingResolver {

    private final ProviderProductMappingRepository repository;

    public ProviderProductMappingResolver(ProviderProductMappingRepository repository) {
        this.repository = repository;
    }

    ProviderMappingSnapshot resolveForNewAttempt(
            String providerCode,
            Long providerId,
            long productSkuId) {
        if ("MOCK".equals(providerCode)) {
            return ProviderMappingSnapshot.mock(productSkuId);
        }
        List<ProviderProductMapping> mappings = repository.findActiveByProviderAndSku(
                providerId, productSkuId);
        if (mappings.size() != 1) {
            throw new ProviderProductMappingUnavailableException();
        }
        ProviderProductMapping mapping = mappings.getFirst();
        return new ProviderMappingSnapshot(
                mapping.id(),
                mapping.externalProductCode(),
                mapping.externalProductUid(),
                mapping.providerCost(),
                mapping.currency());
    }
}
