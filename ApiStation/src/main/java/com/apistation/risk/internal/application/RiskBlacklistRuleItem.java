package com.apistation.risk.internal.application;

import com.apistation.risk.api.RiskLevel;
import com.apistation.risk.api.RiskRuleScope;
import com.apistation.risk.api.RiskRuleStatus;
import com.apistation.risk.internal.domain.RiskBlacklistCondition;
import com.apistation.risk.internal.domain.RiskBlacklistConditionCodec;
import com.apistation.risk.internal.domain.RiskRule;

import java.time.LocalDateTime;

public record RiskBlacklistRuleItem(
        Long id,
        String ruleCode,
        String ruleName,
        RiskRuleScope scope,
        int priority,
        String subjectHash,
        String httpMethod,
        String pathPattern,
        RiskLevel riskLevel,
        RiskRuleStatus status,
        long version,
        LocalDateTime createdAt,
        LocalDateTime updatedAt) {

    static RiskBlacklistRuleItem from(RiskRule rule, RiskBlacklistConditionCodec codec) {
        RiskBlacklistCondition condition = codec.decode(rule.conditionJson());
        return new RiskBlacklistRuleItem(
                rule.id(), rule.ruleCode(), rule.ruleName(), rule.scope(), rule.priority(),
                condition.subjectHash(), condition.httpMethod(), condition.pathPattern(),
                condition.riskLevel(), rule.status(), rule.version(), rule.createdAt(), rule.updatedAt());
    }
}
