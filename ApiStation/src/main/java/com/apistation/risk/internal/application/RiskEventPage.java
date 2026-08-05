package com.apistation.risk.internal.application;

import java.util.List;

public record RiskEventPage(
        List<RiskEventItem> items,
        int page,
        int size,
        long totalElements,
        int totalPages) {
}
