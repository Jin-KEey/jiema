package com.apistation.order.api;

public interface CustomerOrderReader {

    CustomerOrderDetailView getOwned(Long userId, String orderNo);
}
