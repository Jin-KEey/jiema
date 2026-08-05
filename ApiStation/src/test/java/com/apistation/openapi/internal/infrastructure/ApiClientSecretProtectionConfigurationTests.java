package com.apistation.openapi.internal.infrastructure;

import com.apistation.openapi.internal.domain.ApiClientSecretCipher;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ApiClientSecretProtectionConfigurationTests {

    private static final String TEST_KEY = "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=";

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(TestConfiguration.class);

    @Test
    void disabledProtectionDoesNotRegisterCipher() {
        runner.run(context -> {
            assertTrue(context.isRunning());
            assertFalse(context.containsBean("apiClientSecretCipher"));
        });
    }

    @Test
    void enabledProtectionWithValidIndependentKeyRegistersCipher() {
        runner.withPropertyValues(
                        "apistation.openapi.client-secret-protection.enabled=true",
                        "apistation.openapi.client-secret-protection.active-encryption-key=" + TEST_KEY,
                        "apistation.openapi.client-secret-protection.active-key-version=test-v1")
                .run(context -> {
                    assertTrue(context.isRunning());
                    assertTrue(context.getBean(ApiClientSecretCipher.class)
                            instanceof AesGcmApiClientSecretCipher);
                });
    }

    @Test
    void enabledProtectionWithoutKeyFailsClosedWithRedactedDiagnostics() {
        runner.withPropertyValues(
                        "apistation.openapi.client-secret-protection.enabled=true",
                        "apistation.openapi.client-secret-protection.active-key-version=test-v1")
                .run(context -> {
                    Throwable failure = context.getStartupFailure();
                    assertNotNull(failure);
                    String diagnostic = failure == null ? "" : failure.toString();
                    assertFalse(diagnostic.contains(TEST_KEY));
                });
    }

    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties(ApiClientSecretProtectionProperties.class)
    @Import(ApiClientSecretProtectionConfiguration.class)
    static class TestConfiguration {
    }
}
