package com.apistation.product.api;

import java.util.Optional;

public interface ProductSkuIdentityReader {

    Optional<ProductSkuIdentity> findByCode(String skuCode);

    Optional<ProductSkuIdentity> findById(Long skuId);
}
