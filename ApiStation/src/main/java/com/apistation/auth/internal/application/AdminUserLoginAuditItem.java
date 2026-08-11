package com.apistation.auth.internal.application;

import com.apistation.auth.internal.domain.LoginAudit;

import java.time.LocalDateTime;

public record AdminUserLoginAuditItem(
        Long id,
        String result,
        String failureReason,
        String clientIp,
        String userAgent,
        String traceId,
        LocalDateTime createdAt) {

    static AdminUserLoginAuditItem from(LoginAudit audit) {
        return new AdminUserLoginAuditItem(
                audit.id(),
                audit.result(),
                audit.failureReason(),
                audit.clientIp(),
                audit.userAgent(),
                audit.traceId(),
                audit.createdAt());
    }
}
