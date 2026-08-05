package com.apistation.risk.internal.application;

import com.apistation.risk.api.RiskLevel;
import com.apistation.risk.api.RiskRuleScope;
import com.apistation.risk.internal.domain.RiskBlacklistCondition;
import org.springframework.web.util.pattern.PathPattern;

record RiskBlacklistRuleSnapshot(
        Long ruleId,
        String ruleCode,
        RiskRuleScope scope,
        RiskBlacklistCondition condition,
        PathPattern compiledPath,
        RiskLevel riskLevel) {
}
