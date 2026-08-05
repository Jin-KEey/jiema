package com.apistation.openapi.internal.application;

public interface ApiRateLimiter {

    ApiRateLimitDecision acquire(Long apiClientId, int limitPerMinute);
}
