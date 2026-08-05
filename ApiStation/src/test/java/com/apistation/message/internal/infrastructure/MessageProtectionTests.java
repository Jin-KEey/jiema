package com.apistation.message.internal.infrastructure;

import org.junit.jupiter.api.Test;

import java.util.Base64;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MessageProtectionTests {

    private static final String CONTENT = "您的验证码是 654321";

    @Test
    void aesGcmUsesRandomNonceAndKeyedStableHashWithoutLeakingContent() {
        AesGcmSensitiveTextCipher cipher = cipher();

        String first = cipher.encrypt(CONTENT);
        String second = cipher.encrypt(CONTENT);
        String hash = cipher.keyedHash(CONTENT);

        assertTrue(first.startsWith("v2:"));
        assertTrue(second.startsWith("v2:"));
        assertNotEquals(first, second);
        assertFalse(first.contains(CONTENT));
        assertFalse(first.contains("654321"));
        assertEquals(hash, cipher.keyedHash(CONTENT));
        assertEquals(CONTENT, cipher.decrypt(first, "test-v2"));
        assertEquals(64, hash.length());
        assertFalse(hash.contains("654321"));
    }

    @Test
    void propertiesFailClosedAndRedactKey() {
        assertThrows(IllegalArgumentException.class, () ->
                new MessageProtectionProperties(true, null, null, null, null));
        assertThrows(IllegalArgumentException.class, () ->
                new AesGcmSensitiveTextCipher(new MessageProtectionProperties(
                        true, "invalid", "test-v2", null, null)));

        MessageProtectionProperties properties = properties();
        assertFalse(properties.toString().contains(properties.encryptionKey()));
        assertThrows(IllegalArgumentException.class, () ->
                MessageProtectionConfiguration.validateIndependentKeys(
                        properties,
                        Map.of("DB_PASSWORD", properties.encryptionKey())));
    }

    @Test
    void activeAndPreviousKeyWindowDecryptsVersionedCiphertextsAndRejectsUnknownVersion() {
        String oldKey = encodedKey(11);
        String activeKey = encodedKey(71);
        AesGcmSensitiveTextCipher oldCipher = new AesGcmSensitiveTextCipher(
                new MessageProtectionProperties(true, oldKey, "old-v1", null, null));
        String oldCiphertext = oldCipher.encrypt(CONTENT);
        AesGcmSensitiveTextCipher rotated = new AesGcmSensitiveTextCipher(
                new MessageProtectionProperties(
                        true, activeKey, "active-v2", oldKey, "old-v1"));

        assertEquals(CONTENT, rotated.decrypt(oldCiphertext, "old-v1"));
        assertEquals(CONTENT, rotated.decrypt(rotated.encrypt(CONTENT), "active-v2"));
        assertThrows(IllegalStateException.class, () ->
                rotated.decrypt(oldCiphertext, "missing-v9"));
    }

    private static AesGcmSensitiveTextCipher cipher() {
        return new AesGcmSensitiveTextCipher(properties());
    }

    private static MessageProtectionProperties properties() {
        return new MessageProtectionProperties(
                true,
                encodedKey(1),
                "test-v2",
                null,
                null);
    }

    private static String encodedKey(int seed) {
        byte[] key = new byte[32];
        for (int index = 0; index < key.length; index++) {
            key[index] = (byte) (index + seed);
        }
        return Base64.getEncoder().encodeToString(key);
    }
}
