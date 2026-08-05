package com.apistation.auth.internal.domain;

public interface LoginAuditRepository {

    void save(LoginAudit loginAudit);
}
