package com.apistation.product.api;

public interface SellableProductReader {

    SellableProductView getSellableByCode(String skuCode);

    SellableProductPage searchSellable(SellableProductQuery query);
}
