package com.apistation.order.api;

public record CustomerOrderCreateResult(CustomerOrderView order, boolean created) {
}
