package com.apistation.risk.internal.application;

import com.apistation.risk.api.RiskRuleScope;
import com.apistation.risk.api.RiskRuleStatus;

public record RiskRuleQuery(
        String keyword,
        RiskRuleScope scope,
        RiskRuleStatus status,
        int page,
        int size) {
}
