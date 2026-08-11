package com.apistation.auth.internal.web;

import com.apistation.auth.api.AuthErrorCode;
import com.apistation.auth.api.AuthenticatedUser;
import com.apistation.auth.internal.application.ChangeUserStatusCommand;
import com.apistation.auth.internal.application.ChangeUserStatusResult;
import com.apistation.auth.internal.application.AdminCreateUserCommand;
import com.apistation.auth.internal.application.AdminResetUserPasswordCommand;
import com.apistation.auth.internal.application.AdminUpdateUserProfileCommand;
import com.apistation.auth.internal.application.AdminUserItem;
import com.apistation.auth.internal.application.AdminUserLoginAuditPage;
import com.apistation.auth.internal.application.AdminUserManagementService;
import com.apistation.auth.internal.application.AdminUserPage;
import com.apistation.auth.internal.application.AdminUserQuery;
import com.apistation.auth.internal.application.AdminUserQueryService;
import com.apistation.auth.internal.application.AdminUserStatusFilter;
import com.apistation.auth.internal.application.UserStatusService;
import com.apistation.common.api.error.BusinessException;
import com.apistation.common.api.response.ApiResponse;
import jakarta.validation.Valid;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.slf4j.MDC;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.PutMapping;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.time.LocalDateTime;
import java.util.Locale;

@RestController
@RequestMapping("/admin-api/users")
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@Validated
@PreAuthorize("hasRole('ADMIN')")
public class AdminUserController {

    private final UserStatusService userStatusService;
    private final AdminUserQueryService queryService;
    private final AdminUserManagementService managementService;

    public AdminUserController(
            UserStatusService userStatusService,
            AdminUserQueryService queryService,
            AdminUserManagementService managementService) {
        this.userStatusService = userStatusService;
        this.queryService = queryService;
        this.managementService = managementService;
    }

    @GetMapping
    public ResponseEntity<ApiResponse<AdminUserPage>> search(
            @RequestParam(required = false) @Size(max = 128) String keyword,
            @RequestParam(required = false) @Size(max = 32) String status,
            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime createdFrom,
            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime createdTo,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return sensitiveResponse(HttpStatus.OK, queryService.search(new AdminUserQuery(
                keyword,
                parseStatus(status),
                createdFrom,
                createdTo,
                page,
                size)));
    }

    @GetMapping("/{userId}")
    public ResponseEntity<ApiResponse<AdminUserItem>> get(
            @PathVariable @Positive Long userId) {
        return sensitiveResponse(HttpStatus.OK, queryService.get(userId));
    }

    @GetMapping("/{userId}/login-audits")
    public ResponseEntity<ApiResponse<AdminUserLoginAuditPage>> loginAudits(
            @PathVariable @Positive Long userId,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return sensitiveResponse(HttpStatus.OK, queryService.loginAudits(userId, page, size));
    }

    @PostMapping
    public ResponseEntity<ApiResponse<AdminUserItem>> create(
            @AuthenticationPrincipal AuthenticatedUser operator,
            @Valid @RequestBody AdminUserCreateRequest request,
            HttpServletRequest httpRequest) {
        AuthenticatedUser requiredOperator = requireOperator(operator);
        AdminUserItem result = managementService.create(new AdminCreateUserCommand(
                requiredOperator.id(),
                request.username(),
                request.password(),
                request.nickname(),
                request.reason().strip(),
                httpRequest.getRemoteAddr(),
                MDC.get("requestId")));
        return sensitiveResponse(HttpStatus.CREATED, result);
    }

    @PutMapping("/{userId}/profile")
    public ResponseEntity<ApiResponse<AdminUserItem>> updateProfile(
            @AuthenticationPrincipal AuthenticatedUser operator,
            @PathVariable @Positive Long userId,
            @Valid @RequestBody AdminUserProfileUpdateRequest request,
            HttpServletRequest httpRequest) {
        AuthenticatedUser requiredOperator = requireOperator(operator);
        return sensitiveResponse(HttpStatus.OK, managementService.updateProfile(
                new AdminUpdateUserProfileCommand(
                        requiredOperator.id(),
                        userId,
                        request.nickname(),
                        request.version(),
                        request.reason().strip(),
                        httpRequest.getRemoteAddr(),
                        MDC.get("requestId"))));
    }

    @PostMapping("/{userId}/password-reset")
    public ResponseEntity<ApiResponse<AdminUserItem>> resetPassword(
            @AuthenticationPrincipal AuthenticatedUser operator,
            @PathVariable @Positive Long userId,
            @Valid @RequestBody AdminUserPasswordResetRequest request,
            HttpServletRequest httpRequest) {
        AuthenticatedUser requiredOperator = requireOperator(operator);
        return sensitiveResponse(HttpStatus.OK, managementService.resetPassword(
                new AdminResetUserPasswordCommand(
                        requiredOperator.id(),
                        userId,
                        request.newPassword(),
                        request.version(),
                        request.reason().strip(),
                        httpRequest.getRemoteAddr(),
                        MDC.get("requestId"))));
    }

    @PatchMapping("/{userId}/status")
    public ResponseEntity<ApiResponse<UserStatusChangeResponse>> changeStatus(
            @AuthenticationPrincipal AuthenticatedUser operator,
            @PathVariable Long userId,
            @Valid @RequestBody UserStatusChangeRequest request,
            HttpServletRequest httpRequest) {
        AuthenticatedUser requiredOperator = requireOperator(operator);
        ChangeUserStatusResult result = userStatusService.changeStatus(new ChangeUserStatusCommand(
                requiredOperator.id(),
                userId,
                request.status(),
                request.reason().strip(),
                httpRequest.getRemoteAddr(),
                MDC.get("requestId")));
        return sensitiveResponse(HttpStatus.OK, UserStatusChangeResponse.from(result));
    }

    private static AuthenticatedUser requireOperator(AuthenticatedUser operator) {
        if (operator == null) {
            throw new BusinessException(AuthErrorCode.AUTHENTICATION_REQUIRED);
        }
        return operator;
    }

    private static AdminUserStatusFilter parseStatus(String status) {
        if (status == null || status.isBlank()) {
            return null;
        }
        try {
            return AdminUserStatusFilter.valueOf(status.strip().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException exception) {
            throw new BusinessException(AuthErrorCode.INVALID_USER_QUERY);
        }
    }

    private static <T> ResponseEntity<ApiResponse<T>> sensitiveResponse(HttpStatus status, T data) {
        return ResponseEntity.status(status)
                .cacheControl(CacheControl.noStore())
                .body(ApiResponse.success(data));
    }
}
