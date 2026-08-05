package com.apistation.openapi.internal.infrastructure;

import com.apistation.openapi.internal.domain.ApiClientSecretCipher;
import com.apistation.openapi.internal.domain.ProtectedApiClientSecret;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;

final class AesGcmApiClientSecretCipher implements ApiClientSecretCipher {

    private static final String TRANSFORMATION = "AES/GCM/NoPadding";
    private static final String PAYLOAD_VERSION = "v1";
    private static final int IV_LENGTH = 12;
    private static final int TAG_LENGTH_BITS = 128;
    private static final int TAG_LENGTH_BYTES = TAG_LENGTH_BITS / 8;

    private final SecureRandom secureRandom;
    private final String activeKeyVersion;
    private final Map<String, SecretKeySpec> keys;

    AesGcmApiClientSecretCipher(ApiClientSecretProtectionProperties properties) {
        this(properties, new SecureRandom());
    }

    AesGcmApiClientSecretCipher(
            ApiClientSecretProtectionProperties properties,
            SecureRandom secureRandom) {
        if (!properties.enabled()) {
            throw new IllegalArgumentException("API client secret protection must be enabled");
        }
        this.secureRandom = secureRandom;
        this.activeKeyVersion = properties.activeKeyVersion();
        Map<String, SecretKeySpec> resolvedKeys = new LinkedHashMap<>();
        resolvedKeys.put(activeKeyVersion, decodeKey(properties.activeEncryptionKey()));
        if (properties.previousKeyVersion() != null) {
            resolvedKeys.put(
                    properties.previousKeyVersion(),
                    decodeKey(properties.previousEncryptionKey()));
        }
        this.keys = Map.copyOf(resolvedKeys);
    }

    @Override
    public ProtectedApiClientSecret encrypt(String clientId, Long userId, char[] plaintext) {
        requireContext(clientId, userId);
        if (plaintext == null || plaintext.length == 0) {
            throw new IllegalArgumentException("plaintext must not be empty");
        }
        byte[] plaintextBytes = new String(plaintext).getBytes(StandardCharsets.UTF_8);
        try {
            byte[] iv = new byte[IV_LENGTH];
            secureRandom.nextBytes(iv);
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(
                    Cipher.ENCRYPT_MODE,
                    keys.get(activeKeyVersion),
                    new GCMParameterSpec(TAG_LENGTH_BITS, iv));
            cipher.updateAAD(aad(clientId, userId, activeKeyVersion));
            byte[] ciphertext = cipher.doFinal(plaintextBytes);
            byte[] payload = new byte[iv.length + ciphertext.length];
            System.arraycopy(iv, 0, payload, 0, iv.length);
            System.arraycopy(ciphertext, 0, payload, iv.length, ciphertext.length);
            return new ProtectedApiClientSecret(
                    PAYLOAD_VERSION + ":" + Base64.getEncoder().encodeToString(payload),
                    activeKeyVersion);
        } catch (GeneralSecurityException exception) {
            throw encryptionFailure();
        } finally {
            Arrays.fill(plaintextBytes, (byte) 0);
        }
    }

    @Override
    public char[] decrypt(
            String clientId,
            Long userId,
            ProtectedApiClientSecret protectedSecret) {
        requireContext(clientId, userId);
        if (protectedSecret == null) {
            throw decryptionFailure();
        }
        SecretKeySpec key = keys.get(protectedSecret.keyVersion());
        if (key == null || !protectedSecret.ciphertext().startsWith(PAYLOAD_VERSION + ":")) {
            throw decryptionFailure();
        }
        byte[] plaintextBytes = null;
        try {
            byte[] payload = Base64.getDecoder().decode(
                    protectedSecret.ciphertext().substring(PAYLOAD_VERSION.length() + 1));
            if (payload.length <= IV_LENGTH + TAG_LENGTH_BYTES) {
                throw decryptionFailure();
            }
            byte[] iv = Arrays.copyOfRange(payload, 0, IV_LENGTH);
            byte[] ciphertext = Arrays.copyOfRange(payload, IV_LENGTH, payload.length);
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(
                    Cipher.DECRYPT_MODE,
                    key,
                    new GCMParameterSpec(TAG_LENGTH_BITS, iv));
            cipher.updateAAD(aad(clientId, userId, protectedSecret.keyVersion()));
            plaintextBytes = cipher.doFinal(ciphertext);
            return new String(plaintextBytes, StandardCharsets.UTF_8).toCharArray();
        } catch (GeneralSecurityException | IllegalArgumentException exception) {
            throw decryptionFailure();
        } finally {
            if (plaintextBytes != null) {
                Arrays.fill(plaintextBytes, (byte) 0);
            }
        }
    }

    private static SecretKeySpec decodeKey(String encoded) {
        try {
            byte[] decoded = Base64.getDecoder().decode(encoded);
            if (decoded.length != 32) {
                throw invalidKey();
            }
            return new SecretKeySpec(decoded, "AES");
        } catch (IllegalArgumentException exception) {
            throw invalidKey();
        }
    }

    private static byte[] aad(String clientId, Long userId, String keyVersion) {
        return ("apistation:api-client-secret:" + PAYLOAD_VERSION + ":"
                + userId + ":" + clientId + ":" + keyVersion)
                .getBytes(StandardCharsets.UTF_8);
    }

    private static void requireContext(String clientId, Long userId) {
        if (clientId == null || clientId.isBlank() || userId == null || userId <= 0) {
            throw new IllegalArgumentException("API client secret context is invalid");
        }
    }

    private static IllegalArgumentException invalidKey() {
        return new IllegalArgumentException(
                "API client secret protection key must be base64 encoded AES-256 material");
    }

    private static IllegalStateException encryptionFailure() {
        return new IllegalStateException("API client secret encryption failed");
    }

    private static IllegalStateException decryptionFailure() {
        return new IllegalStateException("API client secret decryption failed");
    }
}

