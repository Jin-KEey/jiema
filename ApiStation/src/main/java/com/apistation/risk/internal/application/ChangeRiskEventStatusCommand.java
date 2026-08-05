package com.apistation.risk.internal.application;

import com.apistation.risk.api.RiskEventStatus;

public record ChangeRiskEventStatusCommand(
        String eventNo,
        RiskEventStatus targetStatus,
        String remark,
        Long operatorId,
        String clientIp,
        String traceId) {
}
