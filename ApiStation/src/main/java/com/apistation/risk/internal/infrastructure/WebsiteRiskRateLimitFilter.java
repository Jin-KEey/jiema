package com.apistation.risk.internal.infrastructure;

import com.apistation.auth.api.AuthenticatedUser;
import com.apistation.common.api.response.ApiResponse;
import com.apistation.risk.api.RiskControlUnavailableException;
import com.apistation.risk.api.RiskErrorCode;
import com.apistation.risk.api.RiskGuardDecision;
import com.apistation.risk.api.RiskRequestContext;
import com.apistation.risk.api.RiskRequestGuard;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.MDC;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

final class WebsiteRiskRateLimitFilter extends OncePerRequestFilter {

    static final String EVENT_HEADER = "X-Risk-Event-Id";

    private final RiskRequestGuard requestGuard;
    private final ObjectMapper objectMapper;

    WebsiteRiskRateLimitFilter(RiskRequestGuard requestGuard, ObjectMapper objectMapper) {
        this.requestGuard = requestGuard;
        this.objectMapper = objectMapper;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = pathWithoutContext(request);
        return !(path.startsWith("/api/") || path.startsWith("/admin-api/"))
                || path.equals("/admin-api/risk")
                || path.startsWith("/admin-api/risk/");
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain) throws ServletException, IOException {
        try {
            RiskGuardDecision decision = requestGuard.evaluate(new RiskRequestContext(
                    userId(),
                    null,
                    request.getMethod(),
                    pathWithoutContext(request),
                    request.getRemoteAddr(),
                    MDC.get("requestId")));
            if (decision.allowed()) {
                filterChain.doFilter(request, response);
                return;
            }
            if (decision.retryAfterSeconds() > 0) {
                response.setHeader("Retry-After", Long.toString(decision.retryAfterSeconds()));
            }
            response.setHeader(EVENT_HEADER, decision.eventNo());
            write(response, decision.rejectionType() == com.apistation.risk.api.RiskRejectionType.BLACKLIST
                    ? RiskErrorCode.BLACKLISTED
                    : RiskErrorCode.RATE_LIMIT_EXCEEDED);
        } catch (RiskControlUnavailableException | IllegalArgumentException exception) {
            write(response, RiskErrorCode.CONTROL_UNAVAILABLE);
        }
    }

    private static Long userId() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        return authentication != null && authentication.getPrincipal() instanceof AuthenticatedUser user
                ? user.id()
                : null;
    }

    private void write(HttpServletResponse response, RiskErrorCode errorCode) throws IOException {
        response.setStatus(errorCode.httpStatus());
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setContentType("application/json");
        response.setHeader("Cache-Control", "no-store");
        response.setHeader("Pragma", "no-cache");
        objectMapper.writeValue(response.getOutputStream(), ApiResponse.failure(errorCode));
    }

    private static String pathWithoutContext(HttpServletRequest request) {
        String uri = request.getRequestURI();
        String context = request.getContextPath();
        if (context == null || context.isEmpty()) {
            return uri;
        }
        return uri.startsWith(context) ? uri.substring(context.length()) : uri;
    }
}
