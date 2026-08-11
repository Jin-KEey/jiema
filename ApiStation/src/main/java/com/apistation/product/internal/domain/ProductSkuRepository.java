package com.apistation.product.internal.domain;

import java.util.Optional;

public interface ProductSkuRepository {

    boolean existsBySkuCode(String skuCode);

    boolean existsByDimension(Long countryId, Long serviceId, String operatorCode, String currency);

    Optional<ProductSku> findById(Long skuId);

    Optional<ProductSku> findByIdIncludingDeleted(Long skuId);

    Optional<ProductSku> findBySkuCode(String skuCode);

    ProductSku save(ProductSku productSku);

    SkuDependencyImpact deactivateDependencies(Long skuId);

    SkuDependencyImpact deletePermanently(ProductSku productSku);

    ProductSkuSearchResult search(ProductSkuSearchCriteria criteria, int page, int size);

    ProductSkuSearchResult searchDeleted(ProductSkuSearchCriteria criteria, int page, int size);

    ProductSkuSearchResult searchSellable(Long countryId, Long serviceId, int page, int size);

    ProductSkuSearchResult searchSellable(
            SellableProductSearchCriteria criteria,
            int page,
            int size);

    boolean hasOrderReferences(Long skuId);
}
