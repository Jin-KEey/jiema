package com.apistation.provider.internal.infrastructure;

import java.util.Locale;
import java.util.regex.Pattern;

record ProviderSecretReference(
        String providerCode,
        String environmentVariable,
        String version) {

    private static final Pattern PROVIDER_CODE = Pattern.compile("[A-Z0-9][A-Z0-9_-]{0,63}");
    private static final Pattern ENVIRONMENT_VARIABLE = Pattern.compile("[A-Z][A-Z0-9_]{1,191}");
    private static final Pattern VERSION = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._-]{0,63}");
    private static final String SECRET_PREFIX = "APISTATION_PROVIDER_SECRET_";

    ProviderSecretReference {
        providerCode = normalizeProviderCode(providerCode);
        environmentVariable = requireText(environmentVariable);
        version = requireText(version);
        String requiredPrefix = SECRET_PREFIX + providerCode.replace('-', '_') + "_";
        if (!PROVIDER_CODE.matcher(providerCode).matches()
                || !ENVIRONMENT_VARIABLE.matcher(environmentVariable).matches()
                || !environmentVariable.startsWith(requiredPrefix)
                || environmentVariable.length() == requiredPrefix.length()
                || !VERSION.matcher(version).matches()) {
            throw ProviderCredentialException.invalidConfiguration();
        }
    }

    @Override
    public String toString() {
        return "ProviderSecretReference[providerCode=" + providerCode
                + ", environmentVariable=***, version=" + version + "]";
    }

    private static String normalizeProviderCode(String value) {
        return requireText(value).toUpperCase(Locale.ROOT);
    }

    private static String requireText(String value) {
        if (value == null) {
            throw ProviderCredentialException.invalidConfiguration();
        }
        String normalized = value.strip();
        if (normalized.isEmpty()) {
            throw ProviderCredentialException.invalidConfiguration();
        }
        return normalized;
    }
}
