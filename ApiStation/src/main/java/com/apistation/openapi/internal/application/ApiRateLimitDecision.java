package com.apistation.openapi.internal.application;

public record ApiRateLimitDecision(
        boolean allowed,
        int limit,
        long remaining,
        long retryAfterSeconds) {

    public ApiRateLimitDecision {
        if (limit < 1 || remaining < 0 || retryAfterSeconds < 1) {
            throw new IllegalArgumentException("API rate-limit decision is invalid");
        }
    }
}
