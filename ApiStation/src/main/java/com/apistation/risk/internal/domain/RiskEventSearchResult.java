package com.apistation.risk.internal.domain;

import java.util.List;

public record RiskEventSearchResult(
        List<RiskEvent> items,
        long totalElements,
        int totalPages) {
}
