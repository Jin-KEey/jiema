package com.apistation.risk.internal.application;

import com.apistation.risk.api.RiskEventStatus;
import com.apistation.risk.api.RiskLevel;
import com.apistation.risk.internal.domain.RiskEvent;

import java.time.LocalDateTime;

public record RiskEventItem(
        String eventNo,
        Long ruleId,
        Long userId,
        Long apiClientId,
        String eventType,
        RiskLevel riskLevel,
        String action,
        String subjectType,
        String subjectHash,
        String clientIp,
        RiskEventStatus status,
        String detailJson,
        Long handledBy,
        LocalDateTime handledAt,
        String handleRemark,
        LocalDateTime createdAt,
        LocalDateTime updatedAt) {

    static RiskEventItem from(RiskEvent event) {
        return new RiskEventItem(
                event.eventNo(), event.ruleId(), event.userId(), event.apiClientId(),
                event.eventType(), event.riskLevel(), event.action(), event.subjectType(),
                event.subjectValue(), event.clientIp(), event.status(), event.detailJson(),
                event.handledBy(), event.handledAt(), event.handleRemark(),
                event.createdAt(), event.updatedAt());
    }
}
