package com.apistation.risk.internal.application;

import com.apistation.risk.api.RiskLevel;
import com.apistation.risk.api.RiskRuleScope;
import com.apistation.risk.api.RiskRuleStatus;
import com.apistation.risk.internal.domain.RiskRateLimitCondition;
import com.apistation.risk.internal.domain.RiskRateLimitConditionCodec;
import com.apistation.risk.internal.domain.RiskRule;

import java.time.LocalDateTime;

public record RiskRateLimitRuleItem(
        Long id,
        String ruleCode,
        String ruleName,
        RiskRuleScope scope,
        int priority,
        String httpMethod,
        String pathPattern,
        int limit,
        int windowSeconds,
        RiskLevel riskLevel,
        RiskRuleStatus status,
        long version,
        LocalDateTime createdAt,
        LocalDateTime updatedAt) {

    static RiskRateLimitRuleItem from(RiskRule rule, RiskRateLimitConditionCodec codec) {
        RiskRateLimitCondition condition = codec.decode(rule.conditionJson());
        return new RiskRateLimitRuleItem(
                rule.id(), rule.ruleCode(), rule.ruleName(), rule.scope(), rule.priority(),
                condition.httpMethod(), condition.pathPattern(), condition.limit(),
                condition.windowSeconds(), condition.riskLevel(), rule.status(), rule.version(),
                rule.createdAt(), rule.updatedAt());
    }
}
