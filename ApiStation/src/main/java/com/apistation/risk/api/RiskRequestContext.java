package com.apistation.risk.api;

import java.util.Locale;
import java.util.Objects;

public record RiskRequestContext(
        Long userId,
        Long apiClientId,
        String httpMethod,
        String requestPath,
        String clientIp,
        String requestId) {

    public RiskRequestContext {
        if (userId != null && userId <= 0) {
            throw new IllegalArgumentException("userId must be positive");
        }
        if (apiClientId != null && apiClientId <= 0) {
            throw new IllegalArgumentException("apiClientId must be positive");
        }
        httpMethod = requireText(httpMethod, "httpMethod", 16).toUpperCase(Locale.ROOT);
        requestPath = requirePath(requestPath);
        clientIp = normalizeOptional(clientIp, 64);
        requestId = normalizeOptional(requestId, 64);
    }

    @Override
    public String toString() {
        return "RiskRequestContext[redacted]";
    }

    private static String requirePath(String value) {
        String path = requireText(value, "requestPath", 512);
        if (!path.startsWith("/") || path.indexOf('?') >= 0 || hasUnsafeCharacters(path)) {
            throw new IllegalArgumentException("requestPath is invalid");
        }
        return path;
    }

    private static String requireText(String value, String name, int maximumLength) {
        Objects.requireNonNull(value, name + " must not be null");
        String normalized = value.strip();
        if (normalized.isEmpty() || normalized.length() > maximumLength || hasUnsafeCharacters(normalized)) {
            throw new IllegalArgumentException(name + " is invalid");
        }
        return normalized;
    }

    private static String normalizeOptional(String value, int maximumLength) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String normalized = value.strip();
        return normalized.length() <= maximumLength && !hasUnsafeCharacters(normalized)
                ? normalized
                : null;
    }

    private static boolean hasUnsafeCharacters(String value) {
        return value.codePoints().anyMatch(codePoint ->
                Character.isISOControl(codePoint)
                        || Character.getType(codePoint) == Character.FORMAT);
    }
}
