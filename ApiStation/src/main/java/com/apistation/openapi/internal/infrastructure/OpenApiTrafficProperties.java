package com.apistation.openapi.internal.infrastructure;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "apistation.openapi.traffic")
public record OpenApiTrafficProperties(
        Boolean rateLimitEnabled,
        Boolean requestLogEnabled) {

    public OpenApiTrafficProperties {
        rateLimitEnabled = Boolean.TRUE.equals(rateLimitEnabled);
        requestLogEnabled = Boolean.TRUE.equals(requestLogEnabled);
    }
}
