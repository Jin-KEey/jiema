package com.apistation.risk.internal.domain;

import com.apistation.risk.api.RiskEventStatus;

public record RiskEventSearchCriteria(
        Long ruleId,
        Long userId,
        String clientIp,
        RiskEventStatus status) {
}
