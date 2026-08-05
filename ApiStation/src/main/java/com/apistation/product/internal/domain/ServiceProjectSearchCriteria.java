package com.apistation.product.internal.domain;

import com.apistation.product.api.ServiceStatus;

public record ServiceProjectSearchCriteria(String keyword, ServiceStatus status) {
}
