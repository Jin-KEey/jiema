package com.apistation.product.internal.application;

import com.apistation.product.api.ServiceStatus;

public record ServiceQuery(String keyword, ServiceStatus status, int page, int size) {
}
