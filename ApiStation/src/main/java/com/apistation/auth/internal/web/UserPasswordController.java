package com.apistation.auth.internal.web;

import com.apistation.auth.api.AuthErrorCode;
import com.apistation.auth.api.AuthenticatedUser;
import com.apistation.auth.internal.application.ChangePasswordCommand;
import com.apistation.auth.internal.application.UserPasswordService;
import com.apistation.common.api.error.BusinessException;
import com.apistation.common.api.response.ApiResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.web.authentication.logout.SecurityContextLogoutHandler;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/auth")
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
public class UserPasswordController {

    private final UserPasswordService userPasswordService;
    private final SecurityContextLogoutHandler logoutHandler;

    public UserPasswordController(UserPasswordService userPasswordService) {
        this.userPasswordService = userPasswordService;
        this.logoutHandler = new SecurityContextLogoutHandler();
    }

    @PutMapping("/password")
    public ApiResponse<Void> changePassword(
            @AuthenticationPrincipal AuthenticatedUser currentUser,
            Authentication authentication,
            @Valid @RequestBody UserPasswordChangeRequest request,
            HttpServletRequest servletRequest,
            HttpServletResponse servletResponse) {
        if (currentUser == null) {
            throw new BusinessException(AuthErrorCode.AUTHENTICATION_REQUIRED);
        }
        userPasswordService.changePassword(new ChangePasswordCommand(
                currentUser.id(),
                request.currentPassword(),
                request.newPassword()));
        logoutHandler.logout(servletRequest, servletResponse, authentication);
        return ApiResponse.success(null);
    }
}
