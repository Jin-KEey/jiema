package com.apistation.auth.internal.application;

import java.time.LocalDateTime;
import java.util.Map;

public record OperationAuditItem(
        Long id,
        Long operatorId,
        String operatorType,
        String module,
        String operation,
        String targetType,
        String targetId,
        String result,
        Map<String, Object> detail,
        String clientIp,
        String traceId,
        LocalDateTime createdAt) {

    public OperationAuditItem {
        detail = Map.copyOf(detail);
    }
}
