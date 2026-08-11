package com.apistation.provider.internal.web;

import com.apistation.auth.api.AuthErrorCode;
import com.apistation.auth.api.AuthenticatedUser;
import com.apistation.auth.api.OperationAuditCommand;
import com.apistation.auth.api.OperationAuditWriter;
import com.apistation.common.api.error.BusinessException;
import com.apistation.common.api.response.ApiResponse;
import com.apistation.provider.internal.application.ProviderAdminService;
import com.apistation.provider.internal.application.ProviderAdminSnapshot;
import com.apistation.provider.internal.application.ProviderStatusChangeCommand;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Pattern;
import org.slf4j.MDC;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@Validated
@RestController
@RequestMapping("/admin-api/providers")
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@PreAuthorize("hasRole('ADMIN')")
public class AdminProviderController {

    private static final String OPERATION = "PROVIDER_STATUS_CHANGE";

    private final ProviderAdminService providerAdminService;
    private final OperationAuditWriter auditWriter;

    public AdminProviderController(
            ProviderAdminService providerAdminService,
            OperationAuditWriter auditWriter) {
        this.providerAdminService = providerAdminService;
        this.auditWriter = auditWriter;
    }

    @GetMapping
    public ResponseEntity<ApiResponse<ProviderAdminSnapshot>> list() {
        return response(providerAdminService.list());
    }

    @PatchMapping("/{providerCode}/status")
    public ResponseEntity<ApiResponse<ProviderAdminSnapshot>> changeStatus(
            @AuthenticationPrincipal AuthenticatedUser operator,
            @PathVariable
            @Pattern(regexp = "[A-Za-z0-9][A-Za-z0-9_-]{0,63}") String providerCode,
            @Valid @RequestBody ProviderStatusChangeRequest request,
            HttpServletRequest httpRequest) {
        AuthenticatedUser requiredOperator = requireOperator(operator);
        OperationAuditCommand audit = new OperationAuditCommand(
                requiredOperator.id(),
                "ADMIN",
                "PROVIDER",
                OPERATION,
                "PROVIDER",
                providerCode.toUpperCase(java.util.Locale.ROOT),
                Map.of(
                        "targetStatus", request.status(),
                        "version", Long.toString(request.version()),
                        "reasonLength", Integer.toString(request.reason().strip().length())),
                httpRequest.getRemoteAddr(),
                MDC.get("requestId"));
        try {
            ProviderAdminSnapshot result = providerAdminService.changeStatus(
                    new ProviderStatusChangeCommand(
                            providerCode,
                            request.status(),
                            request.version(),
                            request.reason().strip()));
            auditWriter.recordSuccess(audit);
            return response(result);
        } catch (RuntimeException exception) {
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

    private static <T> ResponseEntity<ApiResponse<T>> response(T data) {
        return ResponseEntity.status(HttpStatus.OK)
                .cacheControl(CacheControl.noStore())
                .body(ApiResponse.success(data));
    }
}
