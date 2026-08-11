package com.apistation.auth.internal.domain;

public interface LoginAuditRepository {

    void save(LoginAudit loginAudit);

    LoginAuditSearchResult searchByUserId(Long userId, int page, int size);
}
