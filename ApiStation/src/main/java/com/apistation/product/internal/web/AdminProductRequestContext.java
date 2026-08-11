package com.apistation.product.internal.web;

import com.apistation.auth.api.AuthErrorCode;
import com.apistation.auth.api.AuthenticatedUser;
import com.apistation.common.api.error.BusinessException;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.MDC;

record AdminProductRequestContext(Long operatorId, String clientIp, String traceId) {

    static final String AUTOMATIC_AUDIT_REASON = "管理员操作（系统自动记录）";

    static AdminProductRequestContext from(
            AuthenticatedUser operator,
            HttpServletRequest request) {
        if (operator == null) {
            throw new BusinessException(AuthErrorCode.AUTHENTICATION_REQUIRED);
        }
        return new AdminProductRequestContext(
                operator.id(), request.getRemoteAddr(), MDC.get("requestId"));
    }

    static String auditReason(String reason) {
        return reason == null || reason.isBlank()
                ? AUTOMATIC_AUDIT_REASON
                : reason.strip();
    }
}
