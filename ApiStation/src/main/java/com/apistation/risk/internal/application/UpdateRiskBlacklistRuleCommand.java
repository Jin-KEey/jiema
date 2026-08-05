package com.apistation.risk.internal.application;

import com.apistation.risk.api.RiskLevel;
import com.apistation.risk.api.RiskRuleScope;

public record UpdateRiskBlacklistRuleCommand(
        Long ruleId,
        String ruleName,
        RiskRuleScope scope,
        int priority,
        String subjectValue,
        String httpMethod,
        String pathPattern,
        RiskLevel riskLevel,
        long version,
        String reason,
        Long operatorId,
        String clientIp,
        String traceId) {
}
