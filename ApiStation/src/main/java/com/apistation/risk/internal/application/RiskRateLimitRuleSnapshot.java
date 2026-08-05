package com.apistation.risk.internal.application;

import com.apistation.risk.api.RiskRuleScope;
import com.apistation.risk.internal.domain.RiskRateLimitCondition;
import org.springframework.web.util.pattern.PathPattern;

record RiskRateLimitRuleSnapshot(
        Long ruleId,
        String ruleCode,
        RiskRuleScope scope,
        RiskRateLimitCondition condition,
        PathPattern compiledPath) {
}
