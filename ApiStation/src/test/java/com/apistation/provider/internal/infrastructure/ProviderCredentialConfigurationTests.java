package com.apistation.provider.internal.infrastructure;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ProviderCredentialConfigurationTests {

    private static final String SECRET_ENV = "APISTATION_PROVIDER_SECRET_EXAMPLE_PRIMARY";
    private static final String TEST_SECRET = "test-only-provider-secret-material";

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withUserConfiguration(
                    CredentialPropertiesScanConfiguration.class,
                    ProviderCredentialConfiguration.class);

    @Test
    void productionDisabledDoesNotRegisterCredentialVault() {
        contextRunner
                .withPropertyValues(
                        "spring.profiles.active=prod",
                        "apistation.provider.credentials.enabled=false")
                .run(context -> {
                    assertNull(context.getStartupFailure());
                    assertFalse(context.containsBean("providerCredentialVault"));
                });
    }

    @Test
    void developmentAndTestProfilesNeverRegisterProductionCredentialVault() {
        for (String profile : new String[]{"dev", "test"}) {
            contextRunner
                    .withPropertyValues(
                            "spring.profiles.active=" + profile,
                            "apistation.provider.credentials.enabled=true",
                            "apistation.provider.credentials.provider-code=EXAMPLE",
                            "apistation.provider.credentials.active-secret-environment-variable=" + SECRET_ENV,
                            "apistation.provider.credentials.active-secret-version=v1",
                            SECRET_ENV + "=" + TEST_SECRET)
                    .run(context -> {
                        assertNull(context.getStartupFailure());
                        assertFalse(context.containsBean("providerCredentialVault"));
                    });
        }
    }

    @Test
    void productionEnabledFailsStartupWhenSecretIsMissing() {
        contextRunnerWithEnvironment(Map.of())
                .withPropertyValues(enabledProductionProperties())
                .run(context -> {
                    assertNotNull(context.getStartupFailure());
                    assertTrue(rootMessage(context.getStartupFailure())
                            .contains("provider credential is unavailable"));
                    assertFalse(rootMessage(context.getStartupFailure()).contains(SECRET_ENV));
                });
    }

    @Test
    void productionEnabledRegistersValidatedRedactedVault() {
        contextRunnerWithEnvironment(Map.of(SECRET_ENV, TEST_SECRET))
                .withPropertyValues(enabledProductionProperties())
                .run(context -> {
                    assertNull(context.getStartupFailure());
                    ProviderCredentialVault vault = context.getBean(ProviderCredentialVault.class);
                    assertEquals("EXAMPLE", vault.providerCode());
                    int resolvedLength = vault.useActiveSecret(value -> value.length);
                    assertEquals(TEST_SECRET.length(), resolvedLength);
                    assertFalse(vault.toString().contains(TEST_SECRET));
                    assertFalse(vault.toString().contains(SECRET_ENV));
                });
    }

    private static String[] enabledProductionProperties() {
        return new String[]{
                "spring.profiles.active=prod",
                "apistation.provider.credentials.enabled=true",
                "apistation.provider.credentials.provider-code=EXAMPLE",
                "apistation.provider.credentials.active-secret-environment-variable=" + SECRET_ENV,
                "apistation.provider.credentials.active-secret-version=v1"
        };
    }

    private ApplicationContextRunner contextRunnerWithEnvironment(Map<String, String> environment) {
        return contextRunner.withBean(
                ProviderSecretResolver.class,
                () -> new SystemEnvironmentProviderSecretResolver(environment::get));
    }

    private static String rootMessage(Throwable failure) {
        Throwable current = failure;
        while (current.getCause() != null) {
            current = current.getCause();
        }
        return current.getMessage() == null ? "" : current.getMessage();
    }

    @Configuration(proxyBeanMethods = false)
    @ConfigurationPropertiesScan(basePackageClasses = ProviderCredentialProperties.class)
    static class CredentialPropertiesScanConfiguration {
    }
}
