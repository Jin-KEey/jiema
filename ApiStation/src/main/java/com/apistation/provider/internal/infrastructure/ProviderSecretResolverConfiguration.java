package com.apistation.provider.internal.infrastructure;

import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

/** Provides one shared, environment-backed secret resolver for provider-scoped vaults. */
@Configuration(proxyBeanMethods = false)
@Profile("prod")
class ProviderSecretResolverConfiguration {

    @Bean
    @ConditionalOnMissingBean(ProviderSecretResolver.class)
    ProviderSecretResolver providerSecretResolver() {
        return new SystemEnvironmentProviderSecretResolver();
    }
}
