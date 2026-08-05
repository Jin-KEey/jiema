package com.apistation.product.api;

import java.util.Optional;

public interface SellableProductCatalog {

    Optional<SellableProductSnapshot> findSellableById(Long skuId);
}
