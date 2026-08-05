package com.apistation.auth.internal.infrastructure;

import com.apistation.auth.internal.domain.OperationAudit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

interface JpaOperationAuditRepository
        extends JpaRepository<OperationAudit, Long>, JpaSpecificationExecutor<OperationAudit> {
}
