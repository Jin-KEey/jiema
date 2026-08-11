package com.apistation.openapi.internal.application;

import com.apistation.openapi.api.ApiClientStatus;

public record AdminApiClientQuery(
        Long userId,
        String keyword,
        ApiClientStatus status,
        int page,
        int size) {
}
