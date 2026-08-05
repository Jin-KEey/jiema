package com.apistation.provider.internal.infrastructure;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ProviderCredentialPropertiesTests {

    @Test
    void disabledConfigurationDoesNotRequireOrExposeSecretReferences() {
        ProviderCredentialProperties properties = new ProviderCredentialProperties(
                false, null, null, null, null, null);

        assertFalse(properties.enabled());
        assertNull(properties.providerCode());
        assertFalse(properties.toString().contains("environmentVariable"));
        assertFalse(properties.toString().contains("secret-value"));
    }

    @Test
    void enabledConfigurationNormalizesProviderAndBuildsVersionedReferences() {
        ProviderCredentialProperties properties = properties(
                "example",
                "APISTATION_PROVIDER_SECRET_EXAMPLE_ACTIVE",
                "v2",
                "APISTATION_PROVIDER_SECRET_EXAMPLE_PREVIOUS",
                "v1");

        ProviderSecretReference active = properties.activeReference();
        ProviderSecretReference previous = properties.previousReference();
        assertEquals("EXAMPLE", properties.providerCode());
        assertEquals("EXAMPLE", active.providerCode());
        assertEquals("v2", active.version());
        assertNotNull(previous);
        assertEquals("v1", previous.version());
        assertFalse(properties.toString().contains(active.environmentVariable()));
        assertFalse(active.toString().contains(active.environmentVariable()));
    }

    @Test
    void enabledConfigurationRequiresCompleteActiveAndPreviousSlots() {
        assertThrows(ProviderCredentialException.class, () -> new ProviderCredentialProperties(
                true, "EXAMPLE", null, "v1", null, null));
        assertThrows(ProviderCredentialException.class, () -> new ProviderCredentialProperties(
                true,
                "EXAMPLE",
                "APISTATION_PROVIDER_SECRET_EXAMPLE_ACTIVE",
                "v2",
                "APISTATION_PROVIDER_SECRET_EXAMPLE_PREVIOUS",
                null));
    }

    @Test
    void secretReferenceMustUseProviderScopedNamespace() {
        ProviderCredentialException exception = assertThrows(
                ProviderCredentialException.class,
                () -> properties("EXAMPLE", "DB_PASSWORD", "v1", null, null));

        assertEquals("provider credential configuration is invalid", exception.getMessage());
        assertFalse(exception.getMessage().contains("DB_PASSWORD"));
    }

    @Test
    void rotationSlotsMustUseDifferentReferencesAndVersions() {
        assertThrows(ProviderCredentialException.class, () -> properties(
                "EXAMPLE",
                "APISTATION_PROVIDER_SECRET_EXAMPLE_ACTIVE",
                "v1",
                "APISTATION_PROVIDER_SECRET_EXAMPLE_ACTIVE",
                "v0"));
        assertThrows(ProviderCredentialException.class, () -> properties(
                "EXAMPLE",
                "APISTATION_PROVIDER_SECRET_EXAMPLE_ACTIVE",
                "v1",
                "APISTATION_PROVIDER_SECRET_EXAMPLE_PREVIOUS",
                "v1"));
    }

    @Test
    void providerCodeAndVersionUseStrictSafeFormats() {
        ProviderCredentialProperties hyphenated = properties(
                "EXAMPLE-HTTP",
                "APISTATION_PROVIDER_SECRET_EXAMPLE_HTTP_ACTIVE",
                "v1",
                null,
                null);
        assertEquals("EXAMPLE-HTTP", hyphenated.providerCode());

        assertThrows(ProviderCredentialException.class, () -> properties(
                "-EXAMPLE",
                "APISTATION_PROVIDER_SECRET_EXAMPLE_ACTIVE",
                "v1",
                null,
                null));
        assertThrows(ProviderCredentialException.class, () -> properties(
                "EXAMPLE",
                "APISTATION_PROVIDER_SECRET_EXAMPLE_ACTIVE",
                "version with spaces",
                null,
                null));
    }

    private static ProviderCredentialProperties properties(
            String providerCode,
            String activeEnvironmentVariable,
            String activeVersion,
            String previousEnvironmentVariable,
            String previousVersion) {
        return new ProviderCredentialProperties(
                true,
                providerCode,
                activeEnvironmentVariable,
                activeVersion,
                previousEnvironmentVariable,
                previousVersion);
    }
}
