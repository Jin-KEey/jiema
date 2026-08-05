package com.apistation.auth.api;

public interface OperationAuditWriter {

    void recordSuccess(OperationAuditCommand command);

    void recordFailureSafely(OperationAuditCommand command);
}
