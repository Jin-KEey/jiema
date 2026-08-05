package com.apistation.auth.internal.application;

import java.time.LocalDateTime;

public record OperationAuditQuery(
        Long operatorId,
        String operation,
        String result,
        String targetType,
        String targetId,
        LocalDateTime from,
        LocalDateTime to,
        int page,
        int size) {
}
