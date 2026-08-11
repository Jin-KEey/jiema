package com.apistation.provider.internal.infrastructure;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** Provider-scoped Haozhuma credential references so Luban and Haozhuma can run together. */
@ConfigurationProperties(prefix = "apistation.provider.haozhuma.credentials")
public record HaozhumaCredentialProperties(
        Boolean enabled,
        String activeSecretEnvironmentVariable,
        String activeSecretVersion,
        String previousSecretEnvironmentVariable,
        String previousSecretVersion) {

    private static final String PROVIDER_CODE = "HAOZHUMA";

    public HaozhumaCredentialProperties {
        enabled = Boolean.TRUE.equals(enabled);
        if (enabled) {
            validate(enabled, activeSecretEnvironmentVariable, activeSecretVersion,
                    previousSecretEnvironmentVariable, previousSecretVersion);
        }
    }

    ProviderSecretReference activeReference() {
        return delegate().activeReference();
    }

    ProviderSecretReference previousReference() {
        return delegate().previousReference();
    }

    private ProviderCredentialProperties delegate() {
        return validate(enabled, activeSecretEnvironmentVariable, activeSecretVersion,
                previousSecretEnvironmentVariable, previousSecretVersion);
    }

    private static ProviderCredentialProperties validate(
            Boolean enabled,
            String activeSecretEnvironmentVariable,
            String activeSecretVersion,
            String previousSecretEnvironmentVariable,
            String previousSecretVersion) {
        return new ProviderCredentialProperties(
                enabled,
                PROVIDER_CODE,
                activeSecretEnvironmentVariable,
                activeSecretVersion,
                previousSecretEnvironmentVariable,
                previousSecretVersion);
    }

    @Override
    public String toString() {
        return "HaozhumaCredentialProperties[enabled=" + enabled
                + ", activeSecret=***, previousSecret=***]";
    }
}
