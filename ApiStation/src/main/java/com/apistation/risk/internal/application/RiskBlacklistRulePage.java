package com.apistation.risk.internal.application;

import java.util.List;

public record RiskBlacklistRulePage(
        List<RiskBlacklistRuleItem> items,
        int page,
        int size,
        long totalElements,
        int totalPages) {
}
