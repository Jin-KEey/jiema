package com.apistation.provider.internal.infrastructure;

import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;

/**
 * 运行时供应商凭据容器。秘密仅在回调期间以 char[] 暂存，回调返回后立即清零。
 */
public final class ProviderCredentialVault {

    private final ProviderSecretReference active;
    private final ProviderSecretReference previous;
    private final ProviderSecretResolver resolver;

    ProviderCredentialVault(
            ProviderSecretReference active,
            ProviderSecretReference previous,
            ProviderSecretResolver resolver) {
        this.active = Objects.requireNonNull(active, "active must not be null");
        this.previous = previous;
        this.resolver = Objects.requireNonNull(resolver, "resolver must not be null");
    }

    public String providerCode() {
        return active.providerCode();
    }

    public String activeVersion() {
        return active.version();
    }

    public Set<String> availableVersions() {
        LinkedHashSet<String> versions = new LinkedHashSet<>();
        versions.add(active.version());
        if (previous != null) {
            versions.add(previous.version());
        }
        return Set.copyOf(versions);
    }

    public <T> T useActiveSecret(Function<char[], T> action) {
        return use(active, action);
    }

    public <T> T useSecretVersion(String version, Function<char[], T> action) {
        if (active.version().equals(version)) {
            return use(active, action);
        }
        if (previous != null && previous.version().equals(version)) {
            return use(previous, action);
        }
        throw ProviderCredentialException.unknownVersion();
    }

    void validateAvailable() {
        useActiveSecret(value -> null);
        if (previous != null) {
            useSecretVersion(previous.version(), value -> null);
        }
    }

    @Override
    public String toString() {
        return "ProviderCredentialVault[providerCode=" + providerCode()
                + ", activeVersion=" + activeVersion()
                + ", versions=" + availableVersions()
                + ", secret=***]";
    }

    private <T> T use(ProviderSecretReference reference, Function<char[], T> action) {
        Objects.requireNonNull(action, "action must not be null");
        try (ResolvedProviderSecret secret = resolver.resolve(reference)) {
            return secret.use(action);
        }
    }
}
