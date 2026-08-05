package com.apistation.risk.internal.domain;

import com.apistation.risk.api.RiskLevel;

import java.util.Locale;
import java.util.Objects;

public record RiskRateLimitCondition(
        String httpMethod,
        String pathPattern,
        int limit,
        int windowSeconds,
        RiskLevel riskLevel) {

    public RiskRateLimitCondition {
        httpMethod = requireText(httpMethod, "httpMethod", 16).toUpperCase(Locale.ROOT);
        if (!"*".equals(httpMethod) && !httpMethod.matches("[A-Z]{3,16}")) {
            throw new IllegalArgumentException("httpMethod is invalid");
        }
        pathPattern = requireText(pathPattern, "pathPattern", 256);
        if ((!pathPattern.startsWith("/api/")
                && !pathPattern.startsWith("/admin-api/")
                && !pathPattern.startsWith("/open-api/"))
                || pathPattern.indexOf('?') >= 0) {
            throw new IllegalArgumentException("pathPattern is invalid");
        }
        if (limit < 1 || limit > 10_000) {
            throw new IllegalArgumentException("limit must be between 1 and 10000");
        }
        if (windowSeconds < 1 || windowSeconds > 3_600) {
            throw new IllegalArgumentException("windowSeconds must be between 1 and 3600");
        }
        riskLevel = Objects.requireNonNullElse(riskLevel, RiskLevel.MEDIUM);
    }

    private static String requireText(String value, String name, int maximumLength) {
        Objects.requireNonNull(value, name + " must not be null");
        String normalized = value.strip();
        if (normalized.isEmpty() || normalized.length() > maximumLength
                || normalized.codePoints().anyMatch(codePoint ->
                Character.isISOControl(codePoint)
                        || Character.getType(codePoint) == Character.FORMAT)) {
            throw new IllegalArgumentException(name + " is invalid");
        }
        return normalized;
    }
}
