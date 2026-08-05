package com.apistation.order.api;

public interface CustomerOrderCreator {

    CustomerOrderCreateResult create(CustomerOrderCreateCommand command);
}
