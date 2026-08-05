package com.apistation.risk.internal.application;

import com.apistation.risk.api.RiskRuleStatus;

public record ChangeRiskRuleStatusCommand(
        Long ruleId,
        RiskRuleStatus targetStatus,
        long version,
        String reason,
        Long operatorId,
        String clientIp,
        String traceId) {
}
