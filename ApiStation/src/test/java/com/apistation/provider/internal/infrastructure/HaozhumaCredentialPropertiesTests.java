package com.apistation.provider.internal.infrastructure;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

class HaozhumaCredentialPropertiesTests {

    @Test
    void enabledConfigurationBuildsProviderScopedReferencesWithoutExposingNames() {
        HaozhumaCredentialProperties properties = new HaozhumaCredentialProperties(
                true,
                "APISTATION_PROVIDER_SECRET_HAOZHUMA_ACTIVE",
                "prod-v2",
                "APISTATION_PROVIDER_SECRET_HAOZHUMA_PREVIOUS",
                "prod-v1");

        assertEquals("HAOZHUMA", properties.activeReference().providerCode());
        assertEquals("prod-v2", properties.activeReference().version());
        assertEquals("prod-v1", properties.previousReference().version());
        assertFalse(properties.toString().contains("APISTATION_PROVIDER_SECRET_HAOZHUMA_ACTIVE"));
    }

    @Test
    void enabledConfigurationRejectsMissingOrCrossProviderReferences() {
        assertThrows(ProviderCredentialException.class, () -> new HaozhumaCredentialProperties(
                true, null, "prod-v1", null, null));
        assertThrows(ProviderCredentialException.class, () -> new HaozhumaCredentialProperties(
                true, "APISTATION_PROVIDER_SECRET_LUBAN_ACTIVE", "prod-v1", null, null));
    }
}
