package com.apistation.provider.internal.infrastructure;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LubanProviderReferenceHasherTests {

    private static final String SECRET_ENV = "APISTATION_PROVIDER_SECRET_LUBAN_TEST";
    private static final String SECRET = "test-luban-secret-long-enough-2026";

    @Test
    void createsStableKeyedCorrelationWithoutRevealingSecretOrReference() {
        LubanProviderReferenceHasher hasher = new LubanProviderReferenceHasher(vault());

        String first = hasher.hash("LUBAN", "230698");
        String replay = hasher.hash("LUBAN", "230698");
        String different = hasher.hash("LUBAN", "230699");

        assertEquals(first, replay);
        assertNotEquals(first, different);
        assertTrue(first.matches("[0-9a-f]{64}"));
        assertFalse(first.contains("230698"));
        assertFalse(first.contains(SECRET));
    }

    private static ProviderCredentialVault vault() {
        return new ProviderCredentialVault(
                new ProviderSecretReference("LUBAN", SECRET_ENV, "v1"),
                null,
                new SystemEnvironmentProviderSecretResolver(
                        name -> Map.of(SECRET_ENV, SECRET).get(name)));
    }
}
