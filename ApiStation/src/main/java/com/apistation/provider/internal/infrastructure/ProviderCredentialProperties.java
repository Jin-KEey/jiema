package com.apistation.provider.internal.infrastructure;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Profile;

import java.util.Locale;

@ConfigurationProperties(prefix = "apistation.provider.credentials")
@Profile("prod")
public record ProviderCredentialProperties(
        Boolean enabled,
        String providerCode,
        String activeSecretEnvironmentVariable,
        String activeSecretVersion,
        String previousSecretEnvironmentVariable,
        String previousSecretVersion) {

    public ProviderCredentialProperties {
        enabled = Boolean.TRUE.equals(enabled);
        providerCode = normalizeProviderCode(providerCode);
        activeSecretEnvironmentVariable = normalize(activeSecretEnvironmentVariable);
        activeSecretVersion = normalize(activeSecretVersion);
        previousSecretEnvironmentVariable = normalize(previousSecretEnvironmentVariable);
        previousSecretVersion = normalize(previousSecretVersion);
        if (enabled) {
            validateRequired(providerCode, activeSecretEnvironmentVariable, activeSecretVersion);
            validatePreviousPair(previousSecretEnvironmentVariable, previousSecretVersion);
            ProviderSecretReference active = new ProviderSecretReference(
                    providerCode, activeSecretEnvironmentVariable, activeSecretVersion);
            ProviderSecretReference previous = previousSecretEnvironmentVariable == null
                    ? null
                    : new ProviderSecretReference(
                            providerCode, previousSecretEnvironmentVariable, previousSecretVersion);
            if (previous != null
                    && (active.environmentVariable().equals(previous.environmentVariable())
                    || active.version().equals(previous.version()))) {
                throw ProviderCredentialException.invalidConfiguration();
            }
        }
    }

    ProviderSecretReference activeReference() {
        requireEnabled();
        return new ProviderSecretReference(
                providerCode, activeSecretEnvironmentVariable, activeSecretVersion);
    }

    ProviderSecretReference previousReference() {
        requireEnabled();
        return previousSecretEnvironmentVariable == null
                ? null
                : new ProviderSecretReference(
                        providerCode, previousSecretEnvironmentVariable, previousSecretVersion);
    }

    @Override
    public String toString() {
        return "ProviderCredentialProperties[enabled=" + enabled
                + ", providerCode=" + providerCode
                + ", activeSecret=***, previousSecret=***]";
    }

    private void requireEnabled() {
        if (!enabled) {
            throw ProviderCredentialException.invalidConfiguration();
        }
    }

    private static void validateRequired(String... values) {
        for (String value : values) {
            if (value == null) {
                throw ProviderCredentialException.invalidConfiguration();
            }
        }
    }

    private static void validatePreviousPair(String environmentVariable, String version) {
        if ((environmentVariable == null) != (version == null)) {
            throw ProviderCredentialException.invalidConfiguration();
        }
    }

    private static String normalizeProviderCode(String value) {
        String normalized = normalize(value);
        return normalized == null ? null : normalized.toUpperCase(Locale.ROOT);
    }

    private static String normalize(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.strip();
    }
}
