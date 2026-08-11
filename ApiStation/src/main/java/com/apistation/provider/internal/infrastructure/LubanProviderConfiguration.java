package com.apistation.provider.internal.infrastructure;

import com.apistation.provider.api.SmsProvider;
import com.apistation.common.api.observability.OperationalMetrics;
import com.apistation.provider.internal.application.ProviderReconciliationQueryService;
import com.apistation.provider.internal.domain.ProviderHistoryReader;
import com.apistation.provider.internal.domain.ProviderReconciliationRepository;
import com.apistation.provider.internal.domain.ProviderReferenceHasher;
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
@ConditionalOnProperty(prefix = "apistation.provider.luban", name = "enabled", havingValue = "true")
@ConditionalOnProperty(prefix = "apistation.provider.credentials", name = "provider-code", havingValue = "LUBAN")
@EnableConfigurationProperties(LubanProviderProperties.class)
class LubanProviderConfiguration {

    /**
     * The Luban adapter uses the Jackson 2 streaming API for its strict,
     * bounded response parser. Spring Boot 4's default MVC mapper is Jackson
     * 3, so the adapter needs an explicit, isolated mapper bean instead of
     * relying on MVC auto-configuration.
     */
    @Bean(name = "lubanObjectMapper")
    com.fasterxml.jackson.databind.ObjectMapper lubanObjectMapper() {
        return new com.fasterxml.jackson.databind.ObjectMapper();
    }

    @Bean
    LubanApiClient lubanApiClient(
            @Qualifier("lubanObjectMapper") ObjectMapper objectMapper,
            @Qualifier("providerCredentialVault") ProviderCredentialVault credentialVault,
            LubanProviderProperties properties) {
        return new LubanApiClient(objectMapper, credentialVault, properties);
    }

    @Bean
    LubanCatalogService lubanCatalogService(
            LubanApiClient client,
            LubanProviderProperties properties) {
        return new LubanCatalogService(client, properties);
    }

    @Bean
    SmsProvider lubanSmsProvider(
            LubanApiClient client,
            LubanProviderProperties properties) {
        return new LubanSmsProvider(client, properties, Clock.systemUTC());
    }

    @Bean(name = "lubanHealthIndicator")
    LubanHealthIndicator lubanHealthIndicator(
            LubanApiClient client,
            OperationalMetrics operationalMetrics) {
        return new LubanHealthIndicator(client, operationalMetrics, Clock.systemUTC());
    }

    @Bean
    ProviderHistoryReader providerHistoryReader(
            LubanApiClient client,
            LubanProviderProperties properties) {
        return new LubanProviderHistoryReader(client, properties);
    }

    @Bean
    ProviderReferenceHasher providerReferenceHasher(
            @Qualifier("providerCredentialVault") ProviderCredentialVault credentialVault) {
        return new LubanProviderReferenceHasher(credentialVault);
    }

    @Bean
    ProviderReconciliationQueryService providerReconciliationQueryService(
            ProviderReconciliationRepository repository,
            ProviderHistoryReader historyReader,
            ProviderReferenceHasher referenceHasher) {
        return new ProviderReconciliationQueryService(repository, historyReader, referenceHasher);
    }
}
