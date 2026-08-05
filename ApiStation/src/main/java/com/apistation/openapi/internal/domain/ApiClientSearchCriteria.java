package com.apistation.openapi.internal.domain;

import com.apistation.openapi.api.ApiClientStatus;

import java.time.LocalDateTime;

public record ApiClientSearchCriteria(
        Long userId,
        String keyword,
        ApiClientStatus status,
        LocalDateTime now) {
}

