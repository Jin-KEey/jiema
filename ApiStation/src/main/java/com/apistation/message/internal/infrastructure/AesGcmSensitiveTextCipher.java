package com.apistation.message.internal.infrastructure;

import com.apistation.message.internal.domain.SensitiveTextCipher;

import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;

final class AesGcmSensitiveTextCipher implements SensitiveTextCipher {

    private static final String TRANSFORMATION = "AES/GCM/NoPadding";
    private static final String HMAC_ALGORITHM = "HmacSHA256";
    private static final String ACTIVE_PAYLOAD_VERSION = "v2";
    private static final String LEGACY_PAYLOAD_VERSION = "v1";
    private static final int IV_LENGTH = 12;
    private static final int TAG_LENGTH = 128;
    private static final int TAG_LENGTH_BYTES = TAG_LENGTH / 8;
    private static final SecureRandom RANDOM = new SecureRandom();

    private final String activeKeyVersion;
    private final Map<String, SecretKeySpec> encryptionKeys;
    private final SecretKeySpec hashKey;

    AesGcmSensitiveTextCipher(MessageProtectionProperties properties) {
        if (!properties.enabled()) {
            throw new IllegalArgumentException("message protection must be enabled");
        }
        this.activeKeyVersion = properties.keyVersion();
        byte[] activeKey = decodeKey(properties.encryptionKey());
        Map<String, SecretKeySpec> keys = new LinkedHashMap<>();
        keys.put(activeKeyVersion, new SecretKeySpec(activeKey, "AES"));
        if (properties.previousKeyVersion() != null) {
            keys.put(
                    properties.previousKeyVersion(),
                    new SecretKeySpec(decodeKey(properties.previousEncryptionKey()), "AES"));
        }
        this.encryptionKeys = Map.copyOf(keys);
        this.hashKey = new SecretKeySpec(activeKey, HMAC_ALGORITHM);
    }

    @Override
    public String encrypt(String plaintext) {
        try {
            byte[] iv = new byte[IV_LENGTH];
            RANDOM.nextBytes(iv);
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(
                    Cipher.ENCRYPT_MODE,
                    encryptionKeys.get(activeKeyVersion),
                    new GCMParameterSpec(TAG_LENGTH, iv));
            cipher.updateAAD(aad(activeKeyVersion));
            byte[] ciphertext = cipher.doFinal(plaintext.getBytes(StandardCharsets.UTF_8));
            byte[] payload = new byte[iv.length + ciphertext.length];
            System.arraycopy(iv, 0, payload, 0, iv.length);
            System.arraycopy(ciphertext, 0, payload, iv.length, ciphertext.length);
            return ACTIVE_PAYLOAD_VERSION + ":" + Base64.getEncoder().encodeToString(payload);
        } catch (GeneralSecurityException exception) {
            throw new IllegalStateException("message encryption failed");
        }
    }

    @Override
    public String decrypt(String ciphertext, String keyVersion) {
        SecretKeySpec key = encryptionKeys.get(keyVersion);
        if (key == null || ciphertext == null) {
            throw decryptionFailure();
        }
        boolean legacy = ciphertext.startsWith(LEGACY_PAYLOAD_VERSION + ":");
        boolean activeFormat = ciphertext.startsWith(ACTIVE_PAYLOAD_VERSION + ":");
        if (!legacy && !activeFormat) {
            throw decryptionFailure();
        }
        byte[] plaintext = null;
        try {
            byte[] payload = Base64.getDecoder().decode(ciphertext.substring(3));
            if (payload.length <= IV_LENGTH + TAG_LENGTH_BYTES) {
                throw decryptionFailure();
            }
            byte[] iv = Arrays.copyOfRange(payload, 0, IV_LENGTH);
            byte[] encrypted = Arrays.copyOfRange(payload, IV_LENGTH, payload.length);
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(TAG_LENGTH, iv));
            if (activeFormat) {
                cipher.updateAAD(aad(keyVersion));
            }
            plaintext = cipher.doFinal(encrypted);
            return new String(plaintext, StandardCharsets.UTF_8);
        } catch (GeneralSecurityException | IllegalArgumentException exception) {
            throw decryptionFailure();
        } finally {
            if (plaintext != null) {
                Arrays.fill(plaintext, (byte) 0);
            }
        }
    }

    @Override
    public String keyedHash(String plaintext) {
        try {
            Mac mac = Mac.getInstance(HMAC_ALGORITHM);
            mac.init(hashKey);
            byte[] digest = mac.doFinal(plaintext.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(digest.length * 2);
            for (byte value : digest) {
                hex.append(String.format("%02x", value));
            }
            return hex.toString();
        } catch (GeneralSecurityException exception) {
            throw new IllegalStateException("message hashing failed");
        }
    }

    @Override
    public String activeKeyVersion() {
        return activeKeyVersion;
    }

    private static byte[] decodeKey(String encoded) {
        try {
            byte[] decoded = Base64.getDecoder().decode(encoded);
            if (decoded.length != 32) {
                throw invalidKey();
            }
            return decoded;
        } catch (IllegalArgumentException exception) {
            throw invalidKey();
        }
    }

    private static byte[] aad(String keyVersion) {
        return ("apistation:message:" + ACTIVE_PAYLOAD_VERSION + ":" + keyVersion)
                .getBytes(StandardCharsets.UTF_8);
    }

    private static IllegalArgumentException invalidKey() {
        return new IllegalArgumentException(
                "message protection key must be base64 encoded AES-256 material");
    }

    private static IllegalStateException decryptionFailure() {
        return new IllegalStateException("message decryption failed");
    }
}
