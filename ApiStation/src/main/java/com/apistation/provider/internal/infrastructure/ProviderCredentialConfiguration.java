package com.apistation.provider.internal.infrastructure;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

@Configuration(proxyBeanMethods = false)
@Profile("prod")
@ConditionalOnProperty(
        prefix = "apistation.provider.credentials",
        name = "enabled",
        havingValue = "true")
@EnableConfigurationProperties(ProviderCredentialProperties.class)
class ProviderCredentialConfiguration {

    @Bean
    @ConditionalOnMissingBean(ProviderSecretResolver.class)
    ProviderSecretResolver providerSecretResolver() {
        return new SystemEnvironmentProviderSecretResolver();
    }

    @Bean
    ProviderCredentialVault providerCredentialVault(
            ProviderCredentialProperties properties,
            ProviderSecretResolver resolver) {
        ProviderCredentialVault vault = new ProviderCredentialVault(
                properties.activeReference(),
                properties.previousReference(),
                resolver);
        vault.validateAvailable();
        return vault;
    }
}
