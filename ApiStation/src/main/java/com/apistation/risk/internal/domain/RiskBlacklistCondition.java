package com.apistation.risk.internal.domain;

import com.apistation.risk.api.RiskLevel;
import com.apistation.risk.api.RiskRuleScope;

import java.util.Locale;
import java.util.Objects;

public record RiskBlacklistCondition(
        String httpMethod,
        String pathPattern,
        String subjectHash,
        RiskLevel riskLevel) {

    public RiskBlacklistCondition {
        httpMethod = normalizeMethod(httpMethod);
        pathPattern = requirePath(pathPattern);
        if (subjectHash != null && !subjectHash.matches("sha256:[0-9a-f]{64}")) {
            throw new IllegalArgumentException("subjectHash is invalid");
        }
        riskLevel = Objects.requireNonNullElse(riskLevel, RiskLevel.MEDIUM);
    }

    public static RiskBlacklistCondition global(
            String httpMethod, String pathPattern, RiskLevel riskLevel) {
        return new RiskBlacklistCondition(httpMethod, pathPattern, null, riskLevel);
    }

    public static RiskBlacklistCondition targeted(
            String httpMethod, String pathPattern, String subjectHash, RiskLevel riskLevel) {
        return new RiskBlacklistCondition(httpMethod, pathPattern, subjectHash, riskLevel);
    }

    private static String normalizeMethod(String value) {
        if (value == null) {
            throw new IllegalArgumentException("httpMethod must not be null");
        }
        String normalized = value.strip().toUpperCase(Locale.ROOT);
        if (!"*".equals(normalized) && !normalized.matches("[A-Z]{1,16}")) {
            throw new IllegalArgumentException("httpMethod is invalid");
        }
        return normalized;
    }

    private static String requirePath(String value) {
        if (value == null) {
            throw new IllegalArgumentException("pathPattern must not be null");
        }
        String normalized = value.strip();
        if (normalized.length() > 256 || normalized.indexOf('?') >= 0
                || !(normalized.startsWith("/api/")
                || normalized.startsWith("/admin-api/")
                || normalized.startsWith("/open-api/"))
                || normalized.codePoints().anyMatch(codePoint ->
                Character.isISOControl(codePoint)
                        || Character.getType(codePoint) == Character.FORMAT)) {
            throw new IllegalArgumentException("pathPattern is invalid");
        }
        return normalized;
    }
}
