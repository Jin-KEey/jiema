package com.apistation.provider.internal.infrastructure;

import com.apistation.common.api.observability.OperationalMetrics;
import com.apistation.provider.api.SmsProvider;
import com.apistation.provider.internal.domain.ProviderReconciliationRepository;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

class HaozhumaProviderConfigurationTests {

    private static final String LUBAN_SECRET_ENV = "APISTATION_PROVIDER_SECRET_LUBAN_ACTIVE";
    private static final String HAOZHUMA_SECRET_ENV = "APISTATION_PROVIDER_SECRET_HAOZHUMA_ACTIVE";

    @Test
    void registersIndependentHaozhumaVaultAlongsideExistingLubanVault() {
        Map<String, String> environment = Map.of(
                LUBAN_SECRET_ENV, "test-only-luban-secret-material",
                HAOZHUMA_SECRET_ENV, "demo-user:demo-password");
        contextRunner(environment)
                .withPropertyValues(
                        "spring.profiles.active=prod",
                        "apistation.provider.credentials.enabled=true",
                        "apistation.provider.credentials.provider-code=LUBAN",
                        "apistation.provider.credentials.active-secret-environment-variable=" + LUBAN_SECRET_ENV,
                        "apistation.provider.credentials.active-secret-version=prod-v1",
                        "apistation.provider.luban.enabled=true",
                        "apistation.provider.luban.allocation-ttl=20m",
                        "apistation.provider.luban.currency=CNY",
                        "apistation.provider.haozhuma.enabled=true",
                        "apistation.provider.haozhuma.currency=CNY",
                        "apistation.provider.haozhuma.credentials.enabled=true",
                        "apistation.provider.haozhuma.credentials.active-secret-environment-variable=" + HAOZHUMA_SECRET_ENV,
                        "apistation.provider.haozhuma.credentials.active-secret-version=prod-v1")
                .run(context -> {
                    assertNull(context.getStartupFailure());
                    ProviderCredentialVault luban = context.getBean(
                            "providerCredentialVault", ProviderCredentialVault.class);
                    ProviderCredentialVault haozhuma = context.getBean(
                            "haozhumaProviderCredentialVault", ProviderCredentialVault.class);
                    assertEquals("LUBAN", luban.providerCode());
                    assertEquals("HAOZHUMA", haozhuma.providerCode());
                    assertNotNull(context.getBean(HaozhumaApiClient.class));
                    assertNotNull(context.getBean(LubanApiClient.class));
                    assertEquals(2, context.getBeansOfType(ProviderCredentialVault.class).size());
                    assertEquals(2, context.getBeansOfType(SmsProvider.class).size());
                });
    }

    private static ApplicationContextRunner contextRunner(Map<String, String> environment) {
        return new ApplicationContextRunner()
                .withUserConfiguration(
                        CredentialPropertiesScanConfiguration.class,
                        ProviderCredentialConfiguration.class,
                        LubanProviderConfiguration.class,
                        HaozhumaProviderConfiguration.class)
                .withBean(ProviderSecretResolver.class,
                        () -> new SystemEnvironmentProviderSecretResolver(environment::get))
                .withBean(OperationalMetrics.class, OperationalMetrics::noop)
                .withBean(ProviderReconciliationRepository.class,
                        () -> (providerCode, limit) -> java.util.List.of());
    }

    @Configuration(proxyBeanMethods = false)
    @ConfigurationPropertiesScan(basePackageClasses = ProviderCredentialProperties.class)
    static class CredentialPropertiesScanConfiguration {
    }
}
