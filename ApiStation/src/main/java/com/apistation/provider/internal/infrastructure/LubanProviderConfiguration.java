package com.apistation.provider.internal.infrastructure;

import com.apistation.provider.api.SmsProvider;
import com.apistation.common.api.observability.OperationalMetrics;
import com.apistation.provider.internal.application.ProviderReconciliationQueryService;
import com.apistation.provider.internal.domain.ProviderHistoryReader;
import com.apistation.provider.internal.domain.ProviderReconciliationRepository;
import com.apistation.provider.internal.domain.ProviderReferenceHasher;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

import java.time.Clock;

@Configuration(proxyBeanMethods = false)
@Profile("prod")
@ConditionalOnProperty(prefix = "apistation.provider.luban", name = "enabled", havingValue = "true")
@EnableConfigurationProperties(LubanProviderProperties.class)
class LubanProviderConfiguration {

    @Bean
    LubanApiClient lubanApiClient(
            ObjectMapper objectMapper,
            ProviderCredentialVault credentialVault,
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
    ProviderReferenceHasher providerReferenceHasher(ProviderCredentialVault credentialVault) {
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
