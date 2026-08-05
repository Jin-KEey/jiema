package com.apistation.risk.internal.application;

import com.apistation.risk.api.RiskLevel;
import com.apistation.risk.api.RiskRuleScope;

public record UpdateRiskRateLimitRuleCommand(
        Long ruleId,
        String ruleName,
        RiskRuleScope scope,
        int priority,
        String httpMethod,
        String pathPattern,
        int limit,
        int windowSeconds,
        RiskLevel riskLevel,
        long version,
        String reason,
        Long operatorId,
        String clientIp,
        String traceId) {
}
