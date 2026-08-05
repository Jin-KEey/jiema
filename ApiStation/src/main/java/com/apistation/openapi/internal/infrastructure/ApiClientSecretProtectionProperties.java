package com.apistation.openapi.internal.infrastructure;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.regex.Pattern;

@ConfigurationProperties(prefix = "apistation.openapi.client-secret-protection")
public record ApiClientSecretProtectionProperties(
        Boolean enabled,
        String activeEncryptionKey,
        String activeKeyVersion,
        String previousEncryptionKey,
        String previousKeyVersion) {

    private static final Pattern KEY_VERSION = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._-]{0,63}");

    public ApiClientSecretProtectionProperties {
        enabled = Boolean.TRUE.equals(enabled);
        activeEncryptionKey = normalize(activeEncryptionKey);
        activeKeyVersion = normalize(activeKeyVersion);
        previousEncryptionKey = normalize(previousEncryptionKey);
        previousKeyVersion = normalize(previousKeyVersion);
        if (enabled) {
            requirePair(activeEncryptionKey, activeKeyVersion);
            requireOptionalPair(previousEncryptionKey, previousKeyVersion);
            validateVersion(activeKeyVersion);
            if (previousKeyVersion != null) {
                validateVersion(previousKeyVersion);
                if (activeKeyVersion.equals(previousKeyVersion)
                        || activeEncryptionKey.equals(previousEncryptionKey)) {
                    throw invalidConfiguration();
                }
            }
        }
    }

    @Override
    public String toString() {
        return "ApiClientSecretProtectionProperties[enabled=" + enabled
                + ", activeEncryptionKey=***, activeKeyVersion=" + activeKeyVersion
                + ", previousEncryptionKey=***, previousKeyVersion=" + previousKeyVersion + "]";
    }

    private static void requirePair(String key, String version) {
        if (key == null || version == null) {
            throw invalidConfiguration();
        }
    }

    private static void requireOptionalPair(String key, String version) {
        if ((key == null) != (version == null)) {
            throw invalidConfiguration();
        }
    }

    private static void validateVersion(String version) {
        if (!KEY_VERSION.matcher(version).matches()) {
            throw invalidConfiguration();
        }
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

    private static IllegalArgumentException invalidConfiguration() {
        return new IllegalArgumentException("API client secret protection configuration is invalid");
    }
}

