package com.apistation.message.internal.infrastructure;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.regex.Pattern;

@ConfigurationProperties(prefix = "apistation.message.protection")
public record MessageProtectionProperties(
        Boolean enabled,
        String encryptionKey,
        String keyVersion,
        String previousEncryptionKey,
        String previousKeyVersion) {

    private static final Pattern KEY_VERSION = Pattern.compile(
            "[A-Za-z0-9][A-Za-z0-9._-]{0,63}");

    public MessageProtectionProperties {
        enabled = Boolean.TRUE.equals(enabled);
        encryptionKey = normalize(encryptionKey);
        keyVersion = normalize(keyVersion);
        previousEncryptionKey = normalize(previousEncryptionKey);
        previousKeyVersion = normalize(previousKeyVersion);
        if (enabled) {
            if (encryptionKey == null) {
                throw invalidConfiguration();
            }
            keyVersion = keyVersion == null ? "v1" : keyVersion;
            validateVersion(keyVersion);
            if ((previousEncryptionKey == null) != (previousKeyVersion == null)) {
                throw invalidConfiguration();
            }
            if (previousKeyVersion != null) {
                validateVersion(previousKeyVersion);
                if (keyVersion.equals(previousKeyVersion)
                        || encryptionKey.equals(previousEncryptionKey)) {
                    throw invalidConfiguration();
                }
            }
        }
    }

    @Override
    public String toString() {
        return "MessageProtectionProperties[enabled=" + enabled
                + ", encryptionKey=***, keyVersion=" + keyVersion
                + ", previousEncryptionKey=***, previousKeyVersion="
                + previousKeyVersion + "]";
    }

    private static String normalize(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String normalized = value.strip();
        if (normalized.length() > 512) {
            throw invalidConfiguration();
        }
        return normalized;
    }

    private static void validateVersion(String value) {
        if (!KEY_VERSION.matcher(value).matches()) {
            throw invalidConfiguration();
        }
    }

    private static IllegalArgumentException invalidConfiguration() {
        return new IllegalArgumentException("message protection configuration is invalid");
    }
}
