package com.apistation.provider.internal.infrastructure;

import com.apistation.provider.api.SmsProvider;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

import java.time.Clock;

@Configuration(proxyBeanMethods = false)
@Profile("prod")
@ConditionalOnProperty(prefix = "apistation.provider.haozhuma", name = "enabled", havingValue = "true")
@ConditionalOnProperty(prefix = "apistation.provider.haozhuma.credentials", name = "enabled", havingValue = "true")
@EnableConfigurationProperties({HaozhumaProviderProperties.class, HaozhumaCredentialProperties.class})
class HaozhumaProviderConfiguration {

    @Bean(name = "haozhumaProviderCredentialVault")
    ProviderCredentialVault haozhumaProviderCredentialVault(
            HaozhumaCredentialProperties credentialProperties,
            ProviderSecretResolver resolver) {
        ProviderCredentialVault vault = new ProviderCredentialVault(
                credentialProperties.activeReference(),
                credentialProperties.previousReference(),
                resolver);
        vault.validateAvailable();
        return vault;
    }

    @Bean(name = "haozhumaObjectMapper")
    ObjectMapper haozhumaObjectMapper() {
        return new ObjectMapper();
    }

    @Bean
    HaozhumaApiClient haozhumaApiClient(
            @Qualifier("haozhumaObjectMapper") ObjectMapper haozhumaObjectMapper,
            @Qualifier("haozhumaProviderCredentialVault") ProviderCredentialVault credentialVault,
            HaozhumaProviderProperties properties) {
        return new HaozhumaApiClient(haozhumaObjectMapper, credentialVault, properties);
    }

    @Bean
    SmsProvider haozhumaSmsProvider(
            HaozhumaApiClient client,
            HaozhumaProviderProperties properties) {
        return new HaozhumaSmsProvider(client, properties, Clock.systemUTC());
    }
}
