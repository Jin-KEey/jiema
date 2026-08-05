package com.apistation.provider.internal.infrastructure;

import org.junit.jupiter.api.Test;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ProviderCredentialVaultTests {

    private static final String ACTIVE_ENV = "APISTATION_PROVIDER_SECRET_EXAMPLE_ACTIVE";
    private static final String PREVIOUS_ENV = "APISTATION_PROVIDER_SECRET_EXAMPLE_PREVIOUS";
    private static final String ACTIVE_SECRET = "test-active-provider-secret-2026";
    private static final String PREVIOUS_SECRET = "test-previous-provider-secret-2026";

    @Test
    void activeAndPreviousVersionsResolveOnDemandAndClearBuffers() {
        Map<String, String> environment = Map.of(
                ACTIVE_ENV, ACTIVE_SECRET,
                PREVIOUS_ENV, PREVIOUS_SECRET);
        ProviderCredentialVault vault = vault(environment, true);
        AtomicReference<char[]> activeBuffer = new AtomicReference<>();
        AtomicReference<char[]> previousBuffer = new AtomicReference<>();

        int activeLength = vault.useActiveSecret(value -> {
            activeBuffer.set(value);
            return value.length;
        });
        int previousLength = vault.useSecretVersion("v1", value -> {
            previousBuffer.set(value);
            return value.length;
        });

        assertEquals(ACTIVE_SECRET.length(), activeLength);
        assertEquals(PREVIOUS_SECRET.length(), previousLength);
        assertTrue(allCleared(activeBuffer.get()));
        assertTrue(allCleared(previousBuffer.get()));
        assertEquals("EXAMPLE", vault.providerCode());
        assertEquals("v2", vault.activeVersion());
        assertEquals(Set.of("v2", "v1"), vault.availableVersions());
    }

    @Test
    void missingInvalidAndUnknownSecretsFailClosedWithoutLeakingValues() {
        ProviderCredentialVault missing = vault(Map.of(), false);
        ProviderCredentialException missingFailure = assertThrows(
                ProviderCredentialException.class,
                () -> missing.useActiveSecret(value -> null));
        assertEquals("provider credential is unavailable", missingFailure.getMessage());

        Map<String, String> shortSecret = Map.of(ACTIVE_ENV, "too-short");
        assertThrows(
                ProviderCredentialException.class,
                () -> vault(shortSecret, false).useActiveSecret(value -> null));

        ProviderCredentialException unknown = assertThrows(
                ProviderCredentialException.class,
                () -> vault(environmentWithActive(), false)
                        .useSecretVersion("unknown", value -> null));
        assertEquals("provider credential version is unavailable", unknown.getMessage());
        assertFalse(unknown.getMessage().contains("unknown"));
    }

    @Test
    void databaseRedisAndMessageSecretsCannotBeReused() {
        for (String reservedProperty : Set.of(
                "DB_PASSWORD",
                "REDIS_PASSWORD",
                "APISTATION_MESSAGE_PROTECTION_ENCRYPTION_KEY")) {
            Map<String, String> environment = Map.of(
                    ACTIVE_ENV, ACTIVE_SECRET,
                    reservedProperty, ACTIVE_SECRET);
            ProviderCredentialException exception = assertThrows(
                    ProviderCredentialException.class,
                    () -> vault(environment, false).useActiveSecret(value -> null));
            assertEquals("provider credential reuses a reserved secret", exception.getMessage());
            assertFalse(exception.getMessage().contains(ACTIVE_SECRET));
        }
    }

    @Test
    void diagnosticStringsNeverContainSecretOrEnvironmentReference() {
        ProviderCredentialVault vault = vault(environmentWithActive(), false);
        String diagnostic = vault.toString();

        assertFalse(diagnostic.contains(ACTIVE_SECRET));
        assertFalse(diagnostic.contains(ACTIVE_ENV));
        assertTrue(diagnostic.contains("secret=***"));
    }

    @Test
    void secretBufferIsClearedWhenConsumerFails() {
        ProviderCredentialVault vault = vault(environmentWithActive(), false);
        AtomicReference<char[]> exposed = new AtomicReference<>();

        assertThrows(IllegalArgumentException.class, () -> vault.useActiveSecret(value -> {
            exposed.set(value);
            throw new IllegalArgumentException("controlled test failure");
        }));

        assertTrue(allCleared(exposed.get()));
    }

    private static ProviderCredentialVault vault(Map<String, String> environment, boolean withPrevious) {
        ProviderSecretReference active = new ProviderSecretReference("EXAMPLE", ACTIVE_ENV, "v2");
        ProviderSecretReference previous = withPrevious
                ? new ProviderSecretReference("EXAMPLE", PREVIOUS_ENV, "v1")
                : null;
        return new ProviderCredentialVault(
                active,
                previous,
                new SystemEnvironmentProviderSecretResolver(environment::get));
    }

    private static Map<String, String> environmentWithActive() {
        return Map.of(ACTIVE_ENV, ACTIVE_SECRET);
    }

    private static boolean allCleared(char[] value) {
        for (char character : value) {
            if (character != '\0') {
                return false;
            }
        }
        return true;
    }
}
