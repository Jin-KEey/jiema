package com.apistation.openapi.internal.application;

import java.time.Duration;
import java.util.Objects;

public record OpenApiAuthenticationPolicy(
        Duration allowedClockSkew,
        Duration nonceRetention) {

    public OpenApiAuthenticationPolicy {
        Objects.requireNonNull(allowedClockSkew, "allowedClockSkew must not be null");
        Objects.requireNonNull(nonceRetention, "nonceRetention must not be null");
    }
}
