package com.apistation.order.api;

public interface CustomerOrderCanceller {

    CustomerOrderCancelResult cancel(CustomerOrderCancelCommand command);
}
