package com.apistation.openapi.internal.web;

import com.apistation.auth.api.AuthErrorCode;
import com.apistation.auth.api.AuthenticatedUser;
import com.apistation.auth.api.CurrentPasswordVerifier;
import com.apistation.common.api.error.BusinessException;
import com.apistation.common.api.response.ApiResponse;
import com.apistation.openapi.api.ApiClientStatus;
import com.apistation.openapi.api.OpenApiErrorCode;
import com.apistation.openapi.internal.application.ApiClientItem;
import com.apistation.openapi.internal.application.ApiClientManagementService;
import com.apistation.openapi.internal.application.ApiClientPage;
import com.apistation.openapi.internal.application.ApiClientQuery;
import com.apistation.openapi.internal.application.ApiClientQueryService;
import com.apistation.openapi.internal.application.ApiClientSecretIssueResult;
import com.apistation.openapi.internal.application.CreateApiClientCommand;
import com.apistation.openapi.internal.application.DisableApiClientCommand;
import com.apistation.openapi.internal.application.ResetApiClientSecretCommand;
import com.apistation.openapi.internal.application.UpdateApiClientIpWhitelistCommand;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Pattern;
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
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Locale;

@Validated
@RestController
@RequestMapping("/api/api-clients")
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@ConditionalOnProperty(
        prefix = "apistation.openapi.client-secret-protection",
        name = "enabled",
        havingValue = "true")
@PreAuthorize("isAuthenticated()")
public class ApiClientController {

    private static final String CLIENT_ID_PATTERN = "^[A-Za-z0-9][A-Za-z0-9_-]{7,63}$";

    private final ApiClientManagementService managementService;
    private final ApiClientQueryService queryService;
    private final CurrentPasswordVerifier currentPasswordVerifier;

    public ApiClientController(
            ApiClientManagementService managementService,
            ApiClientQueryService queryService,
            CurrentPasswordVerifier currentPasswordVerifier) {
        this.managementService = managementService;
        this.queryService = queryService;
        this.currentPasswordVerifier = currentPasswordVerifier;
    }

    @PostMapping
    public ResponseEntity<ApiResponse<ApiClientSecretIssueResult>> create(
            @AuthenticationPrincipal AuthenticatedUser user,
            @Valid @RequestBody ApiClientCreateRequest request,
            HttpServletRequest httpRequest) {
        AuthenticatedUser requiredUser = requireUser(user);
        currentPasswordVerifier.verify(requiredUser.id(), request.currentPassword());
        ApiClientSecretIssueResult result = managementService.create(new CreateApiClientCommand(
                requiredUser.id(),
                request.clientName().strip(),
                request.rateLimitPerMinute(),
                request.expiresAt(),
                httpRequest.getRemoteAddr(),
                MDC.get("requestId")));
        return sensitiveResponse(HttpStatus.CREATED, result);
    }

    @GetMapping("/{clientId}")
    public ResponseEntity<ApiResponse<ApiClientItem>> get(
            @AuthenticationPrincipal AuthenticatedUser user,
            @PathVariable
            @Size(min = 8, max = 64)
            @Pattern(regexp = CLIENT_ID_PATTERN) String clientId) {
        return sensitiveResponse(
                HttpStatus.OK,
                queryService.get(requireUser(user).id(), clientId));
    }

    @GetMapping
    public ResponseEntity<ApiResponse<ApiClientPage>> search(
            @AuthenticationPrincipal AuthenticatedUser user,
            @RequestParam(required = false) @Size(max = 128) String keyword,
            @RequestParam(required = false) @Size(max = 32) String status,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return sensitiveResponse(HttpStatus.OK, queryService.search(new ApiClientQuery(
                requireUser(user).id(), keyword, parseStatus(status), page, size)));
    }

    @PostMapping("/{clientId}/secret/reset")
    public ResponseEntity<ApiResponse<ApiClientSecretIssueResult>> resetSecret(
            @AuthenticationPrincipal AuthenticatedUser user,
            @PathVariable
            @Size(min = 8, max = 64)
            @Pattern(regexp = CLIENT_ID_PATTERN) String clientId,
            @Valid @RequestBody ApiClientSecretResetRequest request,
            HttpServletRequest httpRequest) {
        AuthenticatedUser requiredUser = requireUser(user);
        currentPasswordVerifier.verify(requiredUser.id(), request.currentPassword());
        ApiClientSecretIssueResult result = managementService.resetSecret(
                new ResetApiClientSecretCommand(
                        requiredUser.id(),
                        clientId,
                        request.version(),
                        request.expiresAt(),
                        request.reason().strip(),
                        httpRequest.getRemoteAddr(),
                        MDC.get("requestId")));
        return sensitiveResponse(HttpStatus.OK, result);
    }

    @PostMapping("/{clientId}/disable")
    public ResponseEntity<ApiResponse<ApiClientItem>> disable(
            @AuthenticationPrincipal AuthenticatedUser user,
            @PathVariable
            @Size(min = 8, max = 64)
            @Pattern(regexp = CLIENT_ID_PATTERN) String clientId,
            @Valid @RequestBody ApiClientDisableRequest request,
            HttpServletRequest httpRequest) {
        AuthenticatedUser requiredUser = requireUser(user);
        currentPasswordVerifier.verify(requiredUser.id(), request.currentPassword());
        ApiClientItem result = managementService.disable(new DisableApiClientCommand(
                requiredUser.id(),
                clientId,
                request.version(),
                request.reason().strip(),
                httpRequest.getRemoteAddr(),
                MDC.get("requestId")));
        return sensitiveResponse(HttpStatus.OK, result);
    }

    @PutMapping("/{clientId}/ip-whitelist")
    public ResponseEntity<ApiResponse<ApiClientItem>> updateIpWhitelist(
            @AuthenticationPrincipal AuthenticatedUser user,
            @PathVariable
            @Size(min = 8, max = 64)
            @Pattern(regexp = CLIENT_ID_PATTERN) String clientId,
            @Valid @RequestBody ApiClientIpWhitelistUpdateRequest request,
            HttpServletRequest httpRequest) {
        AuthenticatedUser requiredUser = requireUser(user);
        currentPasswordVerifier.verify(requiredUser.id(), request.currentPassword());
        ApiClientItem result = managementService.updateIpWhitelist(
                new UpdateApiClientIpWhitelistCommand(
                        requiredUser.id(),
                        clientId,
                        request.version(),
                        request.ipWhitelist(),
                        request.reason().strip(),
                        httpRequest.getRemoteAddr(),
                        MDC.get("requestId")));
        return sensitiveResponse(HttpStatus.OK, result);
    }

    private static AuthenticatedUser requireUser(AuthenticatedUser user) {
        if (user == null) {
            throw new BusinessException(AuthErrorCode.AUTHENTICATION_REQUIRED);
        }
        return user;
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

    private static <T> ResponseEntity<ApiResponse<T>> sensitiveResponse(
            HttpStatus status,
            T data) {
        return ResponseEntity.status(status)
                .cacheControl(CacheControl.noStore())
                .body(ApiResponse.success(data));
    }
}
