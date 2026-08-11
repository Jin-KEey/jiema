package com.apistation.product.api;

import java.util.Optional;

/** Exposes the minimum SKU protocol metadata needed by provider mapping validation. */
public interface ProductSkuTypeReader {

    Optional<ProductType> findProductTypeById(Long skuId);
}
