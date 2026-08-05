package com.apistation.auth.internal.infrastructure;

import com.apistation.auth.internal.domain.LoginAudit;
import org.springframework.data.jpa.repository.JpaRepository;

interface JpaLoginAuditRepository extends JpaRepository<LoginAudit, Long> {
}
