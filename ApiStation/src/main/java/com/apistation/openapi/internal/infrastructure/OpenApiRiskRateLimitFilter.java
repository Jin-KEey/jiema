package com.apistation.openapi.internal.infrastructure;

import com.apistation.openapi.internal.application.ApiClientPrincipal;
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

import java.io.IOException;

final class OpenApiRiskRateLimitFilter extends OncePerRequestFilter {

    static final String EVENT_HEADER = "X-Risk-Event-Id";

    private final RiskRequestGuard requestGuard;
    private final OpenApiSecurityErrorWriter errorWriter;

    OpenApiRiskRateLimitFilter(
            RiskRequestGuard requestGuard,
            OpenApiSecurityErrorWriter errorWriter) {
        this.requestGuard = requestGuard;
        this.errorWriter = errorWriter;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain) throws ServletException, IOException {
        ApiClientPrincipal principal = principal();
        if (principal == null) {
            filterChain.doFilter(request, response);
            return;
        }
        try {
            RiskGuardDecision decision = requestGuard.evaluate(new RiskRequestContext(
                    principal.userId(),
                    principal.apiClientId(),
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
            RiskErrorCode errorCode = decision.rejectionType()
                    == com.apistation.risk.api.RiskRejectionType.BLACKLIST
                    ? RiskErrorCode.BLACKLISTED
                    : RiskErrorCode.RATE_LIMIT_EXCEEDED;
            observe(request, errorCode);
            errorWriter.write(response, errorCode);
        } catch (RiskControlUnavailableException | IllegalArgumentException exception) {
            observe(request, RiskErrorCode.CONTROL_UNAVAILABLE);
            errorWriter.write(response, RiskErrorCode.CONTROL_UNAVAILABLE);
        }
    }

    private static ApiClientPrincipal principal() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        return authentication != null && authentication.getPrincipal() instanceof ApiClientPrincipal principal
                ? principal
                : null;
    }

    private static void observe(HttpServletRequest request, RiskErrorCode errorCode) {
        request.setAttribute(OpenApiRequestAttributes.BUSINESS_CODE, errorCode.code());
        request.setAttribute(OpenApiRequestAttributes.BUSINESS_SUCCESS, false);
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
