package com.apistation.auth.internal.domain;

import java.time.LocalDateTime;

public record OperationAuditSearchCriteria(
        Long operatorId,
        String operation,
        String result,
        String targetType,
        String targetId,
        LocalDateTime from,
        LocalDateTime to) {
}
