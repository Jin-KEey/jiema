package com.apistation.auth.internal.infrastructure;

import com.apistation.auth.internal.domain.LoginAudit;
import com.apistation.auth.internal.domain.LoginAuditRepository;
import org.springframework.stereotype.Repository;

@Repository
class LoginAuditRepositoryAdapter implements LoginAuditRepository {

    private final JpaLoginAuditRepository jpaLoginAuditRepository;

    LoginAuditRepositoryAdapter(JpaLoginAuditRepository jpaLoginAuditRepository) {
        this.jpaLoginAuditRepository = jpaLoginAuditRepository;
    }

    @Override
    public void save(LoginAudit loginAudit) {
        jpaLoginAuditRepository.saveAndFlush(loginAudit);
    }
}
