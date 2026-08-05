package com.apistation.risk.internal.application;

import java.util.List;

public record RiskRulePage(
        List<RiskRateLimitRuleItem> items,
        int page,
        int size,
        long totalElements,
        int totalPages) {
}
