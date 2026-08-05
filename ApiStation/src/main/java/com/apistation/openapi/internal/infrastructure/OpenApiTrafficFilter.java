package com.apistation.openapi.internal.infrastructure;

import com.apistation.common.api.error.CommonErrorCode;
import com.apistation.common.api.observability.OperationalMetrics;
import com.apistation.openapi.api.OpenApiErrorCode;
import com.apistation.openapi.internal.application.ApiClientPrincipal;
import com.apistation.openapi.internal.application.ApiRateLimitDecision;
import com.apistation.openapi.internal.application.ApiRateLimitUnavailableException;
import com.apistation.openapi.internal.application.ApiRateLimiter;
import com.apistation.openapi.internal.application.OpenApiRequestLogCommand;
import com.apistation.openapi.internal.application.OpenApiRequestLogService;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.time.Duration;
import java.util.Locale;

final class OpenApiTrafficFilter extends OncePerRequestFilter {

    static final String LIMIT_HEADER = "X-RateLimit-Limit";
    static final String REMAINING_HEADER = "X-RateLimit-Remaining";
    static final String RESET_HEADER = "X-RateLimit-Reset";

    private static final Logger log = LoggerFactory.getLogger(OpenApiTrafficFilter.class);

    private final ApiRateLimiter rateLimiter;
    private final OpenApiRequestLogService requestLogService;
    private final OpenApiSecurityErrorWriter errorWriter;
    private final OperationalMetrics operationalMetrics;

    OpenApiTrafficFilter(
            ApiRateLimiter rateLimiter,
            OpenApiRequestLogService requestLogService,
            OpenApiSecurityErrorWriter errorWriter) {
        this(rateLimiter, requestLogService, errorWriter, OperationalMetrics.noop());
    }

    OpenApiTrafficFilter(
            ApiRateLimiter rateLimiter,
            OpenApiRequestLogService requestLogService,
            OpenApiSecurityErrorWriter errorWriter,
            OperationalMetrics operationalMetrics) {
        this.rateLimiter = rateLimiter;
        this.requestLogService = requestLogService;
        this.errorWriter = errorWriter;
        this.operationalMetrics = operationalMetrics;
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
            if (rateLimiter != null && !applyRateLimit(principal, request, response)) {
                return;
            }
            filterChain.doFilter(request, response);
        } finally {
            recordMetricsSafely(request, response);
            if (requestLogService != null) {
                recordSafely(principal, request, response);
            }
        }
    }

    private void recordMetricsSafely(
            HttpServletRequest request,
            HttpServletResponse response) {
        try {
            String businessCode = attribute(
                    request, OpenApiRequestAttributes.BUSINESS_CODE, String.class);
            Boolean observedSuccess = attribute(
                    request, OpenApiRequestAttributes.BUSINESS_SUCCESS, Boolean.class);
            int status = response.getStatus();
            boolean success = observedSuccess != null
                    ? observedSuccess
                    : status >= 200 && status < 300;
            if (businessCode == null) {
                businessCode = success
                        ? CommonErrorCode.SUCCESS.code()
                        : "OPENAPI_HTTP_" + status;
            }
            operationalMetrics.recordOpenApiRequest(
                    success ? "SUCCESS" : "FAILED",
                    businessCode,
                    Duration.ofMillis(durationMillis(request)));
        } catch (RuntimeException exception) {
            log.warn("openapi_request_metrics_write_failed");
        }
    }

    private boolean applyRateLimit(
            ApiClientPrincipal principal,
            HttpServletRequest request,
            HttpServletResponse response) throws IOException {
        try {
            ApiRateLimitDecision decision = rateLimiter.acquire(
                    principal.apiClientId(), principal.rateLimitPerMinute());
            response.setHeader(LIMIT_HEADER, Integer.toString(decision.limit()));
            response.setHeader(REMAINING_HEADER, Long.toString(decision.remaining()));
            response.setHeader(RESET_HEADER, Long.toString(decision.retryAfterSeconds()));
            if (decision.allowed()) {
                return true;
            }
            response.setHeader("Retry-After", Long.toString(decision.retryAfterSeconds()));
            observe(request, OpenApiErrorCode.API_RATE_LIMIT_EXCEEDED.code(), false);
            errorWriter.write(response, OpenApiErrorCode.API_RATE_LIMIT_EXCEEDED);
            return false;
        } catch (ApiRateLimitUnavailableException exception) {
            log.warn("openapi_rate_limit_unavailable");
            observe(request, OpenApiErrorCode.API_RATE_LIMIT_UNAVAILABLE.code(), false);
            errorWriter.write(response, OpenApiErrorCode.API_RATE_LIMIT_UNAVAILABLE);
            return false;
        }
    }

    private void recordSafely(
            ApiClientPrincipal principal,
            HttpServletRequest request,
            HttpServletResponse response) {
        try {
            String businessCode = attribute(
                    request, OpenApiRequestAttributes.BUSINESS_CODE, String.class);
            Boolean observedSuccess = attribute(
                    request, OpenApiRequestAttributes.BUSINESS_SUCCESS, Boolean.class);
            int status = response.getStatus();
            boolean success = observedSuccess != null
                    ? observedSuccess
                    : status >= 200 && status < 300;
            if (businessCode == null) {
                businessCode = success
                        ? CommonErrorCode.SUCCESS.code()
                        : "OPENAPI_HTTP_" + status;
            }
            requestLogService.record(new OpenApiRequestLogCommand(
                    normalizeOptional(MDC.get("requestId"), 128),
                    principal.apiClientId(),
                    principal.userId(),
                    normalizeMethod(request.getMethod()),
                    OpenApiRequestPathResolver.resolve(request),
                    normalizeOptional(request.getRemoteAddr(), 64),
                    status,
                    businessCode,
                    success,
                    durationMillis(request),
                    attribute(request, OpenApiRequestAttributes.REQUEST_HASH, String.class)));
        } catch (RuntimeException exception) {
            log.warn("openapi_request_log_write_failed");
        }
    }

    private static ApiClientPrincipal principal() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        return authentication != null && authentication.getPrincipal() instanceof ApiClientPrincipal principal
                ? principal
                : null;
    }

    private static void observe(HttpServletRequest request, String code, boolean success) {
        request.setAttribute(OpenApiRequestAttributes.BUSINESS_CODE, code);
        request.setAttribute(OpenApiRequestAttributes.BUSINESS_SUCCESS, success);
    }

    private static long durationMillis(HttpServletRequest request) {
        Long startNanos = attribute(request, OpenApiRequestAttributes.START_NANOS, Long.class);
        if (startNanos == null) {
            return 0;
        }
        return Math.max(0, (System.nanoTime() - startNanos) / 1_000_000);
    }

    private static String normalizeMethod(String method) {
        if (method == null) {
            return "UNKNOWN";
        }
        String normalized = method.toUpperCase(Locale.ROOT);
        return normalized.matches("[A-Z]{1,16}") ? normalized : "UNKNOWN";
    }

    private static String normalizeOptional(String value, int maximumLength) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String normalized = value.strip();
        if (normalized.length() > maximumLength
                || normalized.codePoints().anyMatch(codePoint ->
                Character.isISOControl(codePoint)
                        || Character.getType(codePoint) == Character.FORMAT)) {
            return null;
        }
        return normalized;
    }

    private static <T> T attribute(
            HttpServletRequest request,
            String name,
            Class<T> type) {
        Object value = request.getAttribute(name);
        return type.isInstance(value) ? type.cast(value) : null;
    }
}
