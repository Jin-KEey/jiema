package com.apistation.openapi.internal.application;

public final class ApiRateLimitUnavailableException extends RuntimeException {

    public ApiRateLimitUnavailableException(Throwable cause) {
        super("Open API rate limiter is unavailable", cause);
    }
}
