package com.apistation.auth.internal.web;

import com.apistation.auth.api.AuthErrorCode;
import com.apistation.auth.api.AuthenticatedUser;
import com.apistation.auth.internal.application.LoginCommand;
import com.apistation.auth.internal.application.LoginMetadata;
import com.apistation.auth.internal.application.UserLoginService;
import com.apistation.common.api.error.BusinessException;
import com.apistation.common.api.response.ApiResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.slf4j.MDC;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.context.SecurityContextHolderStrategy;
import org.springframework.security.web.authentication.logout.SecurityContextLogoutHandler;
import org.springframework.security.web.authentication.session.SessionAuthenticationStrategy;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/auth")
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
public class UserSessionController {

    private static final String REQUEST_ID_MDC_KEY = "requestId";

    private final UserLoginService userLoginService;
    private final SecurityContextRepository securityContextRepository;
    private final SessionAuthenticationStrategy sessionAuthenticationStrategy;
    private final SecurityContextHolderStrategy securityContextHolderStrategy;
    private final SecurityContextLogoutHandler logoutHandler;

    public UserSessionController(
            UserLoginService userLoginService,
            SecurityContextRepository securityContextRepository,
            SessionAuthenticationStrategy sessionAuthenticationStrategy) {
        this.userLoginService = userLoginService;
        this.securityContextRepository = securityContextRepository;
        this.sessionAuthenticationStrategy = sessionAuthenticationStrategy;
        this.securityContextHolderStrategy = SecurityContextHolder.getContextHolderStrategy();
        this.logoutHandler = new SecurityContextLogoutHandler();
    }

    @PostMapping("/login")
    public ApiResponse<CurrentUserResponse> login(
            @Valid @RequestBody UserLoginRequest request,
            HttpServletRequest servletRequest,
            HttpServletResponse servletResponse) {
        AuthenticatedUser user = userLoginService.login(
                new LoginCommand(request.username(), request.password()),
                metadata(servletRequest));
        List<GrantedAuthority> authorities = user.roles().stream()
                .map(role -> (GrantedAuthority) new SimpleGrantedAuthority("ROLE_" + role))
                .toList();
        Authentication authentication = new UsernamePasswordAuthenticationToken(
                user,
                null,
                authorities);
        sessionAuthenticationStrategy.onAuthentication(authentication, servletRequest, servletResponse);

        SecurityContext context = securityContextHolderStrategy.createEmptyContext();
        context.setAuthentication(authentication);
        securityContextHolderStrategy.setContext(context);
        securityContextRepository.saveContext(context, servletRequest, servletResponse);
        return ApiResponse.success(CurrentUserResponse.from(user));
    }

    @GetMapping("/me")
    public ApiResponse<CurrentUserResponse> currentUser(Authentication authentication) {
        if (authentication == null || !(authentication.getPrincipal() instanceof AuthenticatedUser user)) {
            throw new BusinessException(AuthErrorCode.AUTHENTICATION_REQUIRED);
        }
        return ApiResponse.success(CurrentUserResponse.from(user));
    }

    @GetMapping("/csrf")
    public ApiResponse<CsrfTokenResponse> csrfToken(CsrfToken csrfToken) {
        return ApiResponse.success(CsrfTokenResponse.from(csrfToken));
    }

    @PostMapping("/logout")
    public ApiResponse<Void> logout(
            Authentication authentication,
            HttpServletRequest request,
            HttpServletResponse response) {
        logoutHandler.logout(request, response, authentication);
        return ApiResponse.success(null);
    }

    private LoginMetadata metadata(HttpServletRequest request) {
        return new LoginMetadata(
                truncate(request.getRemoteAddr(), 64),
                truncate(request.getHeader("User-Agent"), 512),
                truncate(MDC.get(REQUEST_ID_MDC_KEY), 64));
    }

    private String truncate(String value, int maximumLength) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.length() <= maximumLength ? value : value.substring(0, maximumLength);
    }
}
