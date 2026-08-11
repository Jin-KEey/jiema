package com.apistation.auth.internal.infrastructure;

import com.apistation.auth.internal.domain.LoginAudit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

interface JpaLoginAuditRepository extends JpaRepository<LoginAudit, Long> {

    Page<LoginAudit> findByUserIdOrderByCreatedAtDesc(Long userId, Pageable pageable);
}
