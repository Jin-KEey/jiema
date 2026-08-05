package com.apistation.openapi.internal.infrastructure;

import com.apistation.openapi.internal.domain.IssuedApiClientCredential;
import com.apistation.openapi.internal.domain.ProtectedApiClientSecret;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ApiClientSecretProtectionTests {

    private static final String ACTIVE_KEY = "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=";
    private static final String PREVIOUS_KEY = "AQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQE=";

    @Test
    void aesGcmUsesRandomIvAndBindsCiphertextToClientContext() {
        AesGcmApiClientSecretCipher cipher = cipher(ACTIVE_KEY, "test-v2", null, null);
        char[] plaintext = "secret_test_material_1234567890".toCharArray();

        ProtectedApiClientSecret first = cipher.encrypt("client_12345678", 7L, plaintext);
        ProtectedApiClientSecret second = cipher.encrypt("client_12345678", 7L, plaintext);

        assertTrue(first.ciphertext().startsWith("v1:"));
        assertNotEquals(first.ciphertext(), second.ciphertext());
        char[] decrypted = cipher.decrypt("client_12345678", 7L, first);
        try {
            assertArrayEquals(plaintext, decrypted);
        } finally {
            Arrays.fill(decrypted, '\0');
        }
        assertThrows(IllegalStateException.class,
                () -> cipher.decrypt("client_87654321", 7L, first));
        assertThrows(IllegalStateException.class,
                () -> cipher.decrypt("client_12345678", 8L, first));
        assertFalse(first.toString().contains(first.ciphertext()));
    }

    @Test
    void activeAndPreviousKeyVersionsSupportControlledMasterKeyRotation() {
        AesGcmApiClientSecretCipher oldCipher = cipher(PREVIOUS_KEY, "test-v1", null, null);
        ProtectedApiClientSecret oldSecret = oldCipher.encrypt(
                "client_rotation1", 9L, "secret_rotation_material_123".toCharArray());
        AesGcmApiClientSecretCipher rotatedCipher = cipher(
                ACTIVE_KEY, "test-v2", PREVIOUS_KEY, "test-v1");

        char[] decrypted = rotatedCipher.decrypt("client_rotation1", 9L, oldSecret);
        try {
            assertArrayEquals("secret_rotation_material_123".toCharArray(), decrypted);
        } finally {
            Arrays.fill(decrypted, '\0');
        }
        ProtectedApiClientSecret current = rotatedCipher.encrypt(
                "client_rotation1", 9L, "secret_current_material_456".toCharArray());
        assertTrue(current.keyVersion().equals("test-v2"));
        assertThrows(IllegalStateException.class,
                () -> oldCipher.decrypt("client_rotation1", 9L, current));
    }

    @Test
    void configurationFailsClosedAndRedactsAllKeyMaterial() {
        assertThrows(IllegalArgumentException.class, () -> new ApiClientSecretProtectionProperties(
                true, null, "v1", null, null));
        assertThrows(IllegalArgumentException.class, () -> new ApiClientSecretProtectionProperties(
                true, ACTIVE_KEY, "v1", ACTIVE_KEY, "v2"));
        assertThrows(IllegalArgumentException.class, () -> cipher("not-base64", "v1", null, null));

        ApiClientSecretProtectionProperties properties = properties(
                ACTIVE_KEY, "v2", PREVIOUS_KEY, "v1");
        assertFalse(properties.toString().contains(ACTIVE_KEY));
        assertFalse(properties.toString().contains(PREVIOUS_KEY));
        assertThrows(IllegalArgumentException.class, () ->
                ApiClientSecretProtectionConfiguration.validateIndependentKeys(
                        properties, Map.of("DB_PASSWORD", ACTIVE_KEY)));
        assertThrows(IllegalArgumentException.class, () ->
                ApiClientSecretProtectionConfiguration.validateIndependentKeys(
                        properties, Map.of("APISTATION_PROVIDER_SECRET_DEMO_ACTIVE", PREVIOUS_KEY)));
    }

    @Test
    void credentialIssuerGeneratesStrongDistinctRedactedCredentials() {
        AesGcmApiClientSecretCipher cipher = cipher(ACTIVE_KEY, "test-v1", null, null);
        PasswordEncoder encoder = PasswordEncoderFactories.createDelegatingPasswordEncoder();
        SecureApiClientCredentialIssuer issuer = new SecureApiClientCredentialIssuer(
                encoder, cipher, new SecureRandom());

        IssuedApiClientCredential first = issuer.issueForNewClient(11L);
        IssuedApiClientCredential second = issuer.issueForNewClient(11L);

        assertTrue(first.clientId().matches("client_[A-Za-z0-9_-]{32}"));
        assertTrue(first.clientSecret().matches("secret_[A-Za-z0-9_-]{43}"));
        assertNotEquals(first.clientId(), second.clientId());
        assertNotEquals(first.clientSecret(), second.clientSecret());
        assertTrue(encoder.matches(first.clientSecret(), first.material().secretHash()));
        assertFalse(first.material().secretCiphertext().contains(first.clientSecret()));
        char[] decrypted = cipher.decrypt(
                first.clientId(),
                11L,
                new ProtectedApiClientSecret(
                        first.material().secretCiphertext(),
                        first.material().secretKeyVersion()));
        try {
            assertArrayEquals(first.clientSecret().toCharArray(), decrypted);
        } finally {
            Arrays.fill(decrypted, '\0');
        }
        assertFalse(first.toString().contains(first.clientSecret()));
        assertFalse(first.material().toString().contains(first.material().secretHash()));
        assertFalse(issuer.toString().contains(first.clientSecret()));
    }

    private static AesGcmApiClientSecretCipher cipher(
            String activeKey,
            String activeVersion,
            String previousKey,
            String previousVersion) {
        return new AesGcmApiClientSecretCipher(
                properties(activeKey, activeVersion, previousKey, previousVersion));
    }

    private static ApiClientSecretProtectionProperties properties(
            String activeKey,
            String activeVersion,
            String previousKey,
            String previousVersion) {
        return new ApiClientSecretProtectionProperties(
                true, activeKey, activeVersion, previousKey, previousVersion);
    }
}
