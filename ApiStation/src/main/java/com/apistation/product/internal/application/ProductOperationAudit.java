package com.apistation.product.internal.application;

import com.apistation.auth.api.OperationAuditCommand;
import com.apistation.auth.api.OperationAuditWriter;
import com.apistation.product.api.ProductErrorCode;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

@Component
public final class ProductOperationAudit {

    private static final String OPERATOR_TYPE = "ADMIN";
    private static final String MODULE = "PRODUCT";

    private final OperationAuditWriter operationAuditWriter;

    public ProductOperationAudit(OperationAuditWriter operationAuditWriter) {
        this.operationAuditWriter = operationAuditWriter;
    }

    public void recordSuccess(
            String targetType,
            String operation,
            String targetId,
            Long operatorId,
            String clientIp,
            String traceId,
            Map<String, String> details) {
        operationAuditWriter.recordSuccess(command(
                targetType, operation, targetId, operatorId, clientIp, traceId, details));
    }

    public void recordFailure(
            String targetType,
            String operation,
            String targetId,
            Long operatorId,
            String clientIp,
            String traceId,
            Map<String, String> details,
            ProductErrorCode errorCode) {
        Map<String, String> controlled = new LinkedHashMap<>(details);
        controlled.put("errorCode", errorCode.code());
        operationAuditWriter.recordFailureSafely(command(
                targetType, operation, targetId, operatorId, clientIp, traceId, controlled));
    }

    private static OperationAuditCommand command(
            String targetType,
            String operation,
            String targetId,
            Long operatorId,
            String clientIp,
            String traceId,
            Map<String, String> details) {
        return new OperationAuditCommand(
                operatorId,
                OPERATOR_TYPE,
                MODULE,
                operation,
                targetType,
                targetId,
                details,
                clientIp,
                traceId);
    }
}
