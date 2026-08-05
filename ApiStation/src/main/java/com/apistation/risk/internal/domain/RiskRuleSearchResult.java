package com.apistation.risk.internal.domain;

import java.util.List;

public record RiskRuleSearchResult(
        List<RiskRule> items,
        long totalElements,
        int totalPages) {
}
