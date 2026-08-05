package com.apistation.auth.internal.infrastructure;

import com.apistation.auth.api.AuthenticatedUser;
import com.apistation.auth.internal.application.AuthenticatedUserSessionService;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.security.authentication.InsufficientAuthenticationException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.context.SecurityContextHolderStrategy;
import org.springframework.security.web.authentication.logout.SecurityContextLogoutHandler;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;
import java.util.Optional;

@Component
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@ConditionalOnBean(AuthenticatedUserSessionService.class)
class AuthenticatedUserSessionFilter extends OncePerRequestFilter {

    private final AuthenticatedUserSessionService sessionService;
    private final SecurityContextRepository securityContextRepository;
    private final ApiSecurityErrorHandler securityErrorHandler;
    private final SecurityContextHolderStrategy securityContextHolderStrategy;
    private final SecurityContextLogoutHandler logoutHandler;

    AuthenticatedUserSessionFilter(
            AuthenticatedUserSessionService sessionService,
            SecurityContextRepository securityContextRepository,
            ApiSecurityErrorHandler securityErrorHandler) {
        this.sessionService = sessionService;
        this.securityContextRepository = securityContextRepository;
        this.securityErrorHandler = securityErrorHandler;
        this.securityContextHolderStrategy = SecurityContextHolder.getContextHolderStrategy();
        this.logoutHandler = new SecurityContextLogoutHandler();
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain) throws ServletException, IOException {
        Authentication authentication = securityContextHolderStrategy.getContext().getAuthentication();
        if (authentication == null
                || !authentication.isAuthenticated()
                || !(authentication.getPrincipal() instanceof AuthenticatedUser sessionUser)) {
            filterChain.doFilter(request, response);
            return;
        }

        Optional<AuthenticatedUser> refreshed = sessionService.refresh(sessionUser);
        if (refreshed.isEmpty()) {
            logoutHandler.logout(request, response, authentication);
            securityErrorHandler.commence(
                    request,
                    response,
                    new InsufficientAuthenticationException("Session user is unavailable"));
            return;
        }

        AuthenticatedUser refreshedUser = refreshed.get();
        if (!refreshedUser.equals(sessionUser)) {
            List<GrantedAuthority> authorities = refreshedUser.roles().stream()
                    .map(role -> (GrantedAuthority) new SimpleGrantedAuthority("ROLE_" + role))
                    .toList();
            Authentication refreshedAuthentication = new UsernamePasswordAuthenticationToken(
                    refreshedUser,
                    null,
                    authorities);
            SecurityContext context = securityContextHolderStrategy.createEmptyContext();
            context.setAuthentication(refreshedAuthentication);
            securityContextHolderStrategy.setContext(context);
            securityContextRepository.saveContext(context, request, response);
        }
        filterChain.doFilter(request, response);
    }
}
