package com.apistation.auth.internal.web;

import com.apistation.auth.api.AuthErrorCode;
import com.apistation.auth.api.AuthenticatedUser;
import com.apistation.auth.internal.application.ChangeUserStatusCommand;
import com.apistation.auth.internal.application.ChangeUserStatusResult;
import com.apistation.auth.internal.application.UserStatusService;
import com.apistation.common.api.error.BusinessException;
import com.apistation.common.api.response.ApiResponse;
import jakarta.validation.Valid;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.slf4j.MDC;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/admin-api/users")
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
public class AdminUserController {

    private final UserStatusService userStatusService;

    public AdminUserController(UserStatusService userStatusService) {
        this.userStatusService = userStatusService;
    }

    @PatchMapping("/{userId}/status")
    @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<UserStatusChangeResponse> changeStatus(
            @AuthenticationPrincipal AuthenticatedUser operator,
            @PathVariable Long userId,
            @Valid @RequestBody UserStatusChangeRequest request,
            HttpServletRequest httpRequest) {
        if (operator == null) {
            throw new BusinessException(AuthErrorCode.AUTHENTICATION_REQUIRED);
        }
        ChangeUserStatusResult result = userStatusService.changeStatus(new ChangeUserStatusCommand(
                operator.id(),
                userId,
                request.status(),
                request.reason().strip(),
                httpRequest.getRemoteAddr(),
                MDC.get("requestId")));
        return ApiResponse.success(UserStatusChangeResponse.from(result));
    }
}
