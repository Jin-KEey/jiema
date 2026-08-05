package com.apistation.provider.internal.web;

import com.apistation.auth.api.AuthErrorCode;
import com.apistation.auth.api.AuthenticatedUser;
import com.apistation.auth.api.OperationAuditCommand;
import com.apistation.auth.api.OperationAuditWriter;
import com.apistation.common.api.error.BusinessException;
import com.apistation.common.api.response.ApiResponse;
import com.apistation.provider.api.SmsProviderException;
import com.apistation.provider.internal.application.ProviderReconciliationQueryService;
import com.apistation.provider.internal.application.ProviderReconciliationReport;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import org.slf4j.MDC;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Profile;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Validated
@RestController
@Profile("prod")
@RequestMapping("/admin-api/providers/luban/reconciliations")
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@ConditionalOnProperty(prefix = "apistation.provider.luban", name = "enabled", havingValue = "true")
@PreAuthorize("hasRole('ADMIN')")
public class AdminProviderReconciliationController {

    private static final String OPERATION = "PROVIDER_RECONCILIATION_READ";

    private final ProviderReconciliationQueryService queryService;
    private final OperationAuditWriter auditWriter;

    public AdminProviderReconciliationController(
            ProviderReconciliationQueryService queryService,
            OperationAuditWriter auditWriter) {
        this.queryService = queryService;
        this.auditWriter = auditWriter;
    }

    @GetMapping
    public ApiResponse<ProviderReconciliationReport> report(
            @AuthenticationPrincipal AuthenticatedUser operator,
            @RequestParam(defaultValue = "en")
            @Pattern(regexp = "en|zh") String language,
            @RequestParam(defaultValue = "1") @Min(1) @Max(1000) int page,
            @RequestParam(defaultValue = "50") @Min(1) @Max(100) int localLimit,
            HttpServletRequest request)
            throws SmsProviderException {
        AuthenticatedUser requiredOperator = requireOperator(operator);
        OperationAuditCommand audit = audit(
                requiredOperator.id(), language, page, localLimit, request.getRemoteAddr());
        try {
            ProviderReconciliationReport report = queryService.report(language, page, localLimit);
            auditWriter.recordSuccess(audit);
            return ApiResponse.success(report);
        } catch (SmsProviderException | RuntimeException exception) {
            auditWriter.recordFailureSafely(audit);
            throw exception;
        }
    }

    private static AuthenticatedUser requireOperator(AuthenticatedUser operator) {
        if (operator == null) {
            throw new BusinessException(AuthErrorCode.AUTHENTICATION_REQUIRED);
        }
        return operator;
    }

    private static OperationAuditCommand audit(
            Long operatorId,
            String language,
            int page,
            int localLimit,
            String clientIp) {
        return new OperationAuditCommand(
                operatorId,
                "ADMIN",
                "PROVIDER",
                OPERATION,
                "PROVIDER",
                LubanProviderCode.VALUE,
                java.util.Map.of(
                        "providerCode", LubanProviderCode.VALUE,
                        "language", language,
                        "page", Integer.toString(page),
                        "localLimit", Integer.toString(localLimit)),
                clientIp,
                MDC.get("requestId"));
    }

    private static final class LubanProviderCode {
        private static final String VALUE = "LUBAN";

        private LubanProviderCode() {
        }
    }
}
