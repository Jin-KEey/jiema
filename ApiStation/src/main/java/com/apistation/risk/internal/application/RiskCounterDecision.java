package com.apistation.risk.internal.application;

public record RiskCounterDecision(
        boolean allowed,
        long observed,
        int limit,
        long remaining,
        long retryAfterSeconds) {

    public RiskCounterDecision {
        if (observed < 1 || limit < 1 || remaining < 0 || retryAfterSeconds < 1) {
            throw new IllegalArgumentException("risk counter decision is invalid");
        }
    }
}
