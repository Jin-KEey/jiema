package com.apistation.auth.api;

import java.util.Map;
import java.util.Objects;

public record OperationAuditCommand(
        Long operatorId,
        String operatorType,
        String module,
        String operation,
        String targetType,
        String targetId,
        Map<String, String> details,
        String clientIp,
        String traceId) {

    public OperationAuditCommand {
        Objects.requireNonNull(operatorId, "operatorId must not be null");
        Objects.requireNonNull(operatorType, "operatorType must not be null");
        Objects.requireNonNull(module, "module must not be null");
        Objects.requireNonNull(operation, "operation must not be null");
        details = details == null ? Map.of() : Map.copyOf(details);
    }
}
