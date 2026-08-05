package com.apistation.auth.internal.domain;

public interface OperationAuditRepository {

    void save(OperationAudit operationAudit);

    OperationAuditSearchResult search(
            OperationAuditSearchCriteria criteria,
            int page,
            int size);
}
