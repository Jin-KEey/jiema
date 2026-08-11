package com.apistation.openapi.internal.web;

import com.apistation.auth.api.AuthErrorCode;
import com.apistation.auth.api.AuthenticatedUser;
import com.apistation.common.api.error.BusinessException;
import com.apistation.common.api.response.ApiResponse;
import com.apistation.openapi.api.ApiClientStatus;
import com.apistation.openapi.api.OpenApiErrorCode;
import com.apistation.openapi.internal.application.AdminApiClientItem;
import com.apistation.openapi.internal.application.AdminApiClientManagementService;
import com.apistation.openapi.internal.application.AdminApiClientPage;
import com.apistation.openapi.internal.application.AdminApiClientQuery;
import com.apistation.openapi.internal.application.AdminApiClientQueryService;
import com.apistation.openapi.internal.application.AdminDisableApiClientCommand;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import org.slf4j.MDC;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Locale;

@Validated
@RestController
@RequestMapping("/admin-api/api-clients")
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@ConditionalOnProperty(
        prefix = "apistation.openapi.client-secret-protection",
        name = "enabled",
        havingValue = "true")
@PreAuthorize("hasRole('ADMIN')")
public class AdminApiClientController {

    private static final String CLIENT_ID_PATTERN = "^[A-Za-z0-9][A-Za-z0-9_-]{7,63}$";

    private final AdminApiClientQueryService queryService;
    private final AdminApiClientManagementService managementService;

    public AdminApiClientController(
            AdminApiClientQueryService queryService,
            AdminApiClientManagementService managementService) {
        this.queryService = queryService;
        this.managementService = managementService;
    }

    @GetMapping
    public ResponseEntity<ApiResponse<AdminApiClientPage>> search(
            @RequestParam(required = false) @Positive Long userId,
            @RequestParam(required = false) @Size(max = 128) String keyword,
            @RequestParam(required = false) @Size(max = 32) String status,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return sensitiveResponse(HttpStatus.OK, queryService.search(new AdminApiClientQuery(
                userId, keyword, parseStatus(status), page, size)));
    }

    @GetMapping("/{clientId}")
    public ResponseEntity<ApiResponse<AdminApiClientItem>> get(
            @PathVariable
            @Size(min = 8, max = 64)
            @Pattern(regexp = CLIENT_ID_PATTERN) String clientId) {
        return sensitiveResponse(HttpStatus.OK, queryService.get(clientId));
    }

    @PostMapping("/{clientId}/disable")
    public ResponseEntity<ApiResponse<AdminApiClientItem>> disable(
            @AuthenticationPrincipal AuthenticatedUser operator,
            @PathVariable
            @Size(min = 8, max = 64)
            @Pattern(regexp = CLIENT_ID_PATTERN) String clientId,
            @Valid @RequestBody AdminApiClientDisableRequest request,
            HttpServletRequest httpRequest) {
        AuthenticatedUser requiredOperator = requireOperator(operator);
        AdminApiClientItem result = managementService.disable(new AdminDisableApiClientCommand(
                requiredOperator.id(),
                clientId,
                request.version(),
                request.reason().strip(),
                httpRequest.getRemoteAddr(),
                MDC.get("requestId")));
        return sensitiveResponse(HttpStatus.OK, result);
    }

    private static AuthenticatedUser requireOperator(AuthenticatedUser operator) {
        if (operator == null) {
            throw new BusinessException(AuthErrorCode.AUTHENTICATION_REQUIRED);
        }
        return operator;
    }

    private static ApiClientStatus parseStatus(String status) {
        if (status == null || status.isBlank()) {
            return null;
        }
        try {
            return ApiClientStatus.valueOf(status.strip().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException exception) {
            throw new BusinessException(OpenApiErrorCode.INVALID_API_CLIENT_QUERY);
        }
    }

    private static <T> ResponseEntity<ApiResponse<T>> sensitiveResponse(HttpStatus status, T data) {
        return ResponseEntity.status(status)
                .cacheControl(CacheControl.noStore())
                .body(ApiResponse.success(data));
    }
}
