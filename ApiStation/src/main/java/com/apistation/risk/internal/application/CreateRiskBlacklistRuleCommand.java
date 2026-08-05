package com.apistation.risk.internal.application;

import com.apistation.risk.api.RiskLevel;
import com.apistation.risk.api.RiskRuleScope;
import com.apistation.risk.api.RiskRuleStatus;

public record CreateRiskBlacklistRuleCommand(
        String ruleCode,
        String ruleName,
        RiskRuleScope scope,
        int priority,
        String subjectValue,
        String httpMethod,
        String pathPattern,
        RiskLevel riskLevel,
        RiskRuleStatus status,
        Long operatorId,
        String clientIp,
        String traceId) {
}
