package com.apistation.risk.internal.domain;

import com.apistation.risk.api.RiskRuleScope;
import com.apistation.risk.api.RiskRuleStatus;

public record RiskRuleSearchCriteria(
        String keyword,
        RiskRuleScope scope,
        RiskRuleStatus status) {
}
