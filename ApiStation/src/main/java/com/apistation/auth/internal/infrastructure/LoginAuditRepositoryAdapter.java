package com.apistation.auth.internal.infrastructure;

import com.apistation.auth.internal.domain.LoginAudit;
import com.apistation.auth.internal.domain.LoginAuditRepository;
import com.apistation.auth.internal.domain.LoginAuditSearchResult;
import org.springframework.data.domain.PageRequest;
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

    @Override
    public LoginAuditSearchResult searchByUserId(Long userId, int page, int size) {
        var result = jpaLoginAuditRepository.findByUserIdOrderByCreatedAtDesc(
                userId,
                PageRequest.of(page, size));
        return new LoginAuditSearchResult(
                result.getContent(),
                result.getTotalElements(),
                result.getTotalPages());
    }
}
