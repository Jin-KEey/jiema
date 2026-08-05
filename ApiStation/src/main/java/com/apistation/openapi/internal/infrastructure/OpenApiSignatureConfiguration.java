package com.apistation.openapi.internal.infrastructure;

import com.apistation.openapi.internal.application.OpenApiAuthenticationPolicy;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
class OpenApiSignatureConfiguration {

    @Bean
    @ConditionalOnProperty(
            prefix = "apistation.openapi.signature",
            name = "enabled",
            havingValue = "true")
    OpenApiAuthenticationPolicy openApiAuthenticationPolicy(
            OpenApiSignatureProperties properties) {
        return new OpenApiAuthenticationPolicy(
                properties.allowedClockSkew(),
                properties.nonceRetention());
    }
}
