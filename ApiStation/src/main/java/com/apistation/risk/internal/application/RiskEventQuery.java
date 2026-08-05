package com.apistation.risk.internal.application;

import com.apistation.risk.api.RiskEventStatus;

public record RiskEventQuery(
        Long ruleId,
        Long userId,
        String clientIp,
        RiskEventStatus status,
        int page,
        int size) {
}
