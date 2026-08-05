package com.apistation.provider.internal.domain;

import java.util.List;

public interface ProviderProductMappingRepository {

    List<ProviderProductMapping> findActiveByProviderAndSku(Long providerId, Long productSkuId);
}
