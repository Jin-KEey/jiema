package com.apistation.provider.internal.infrastructure;

import java.util.Arrays;
import java.util.Objects;
import java.util.function.Function;

final class ResolvedProviderSecret implements AutoCloseable {

    private final String version;
    private final char[] value;
    private boolean destroyed;

    ResolvedProviderSecret(String version, char[] value) {
        this.version = Objects.requireNonNull(version, "version must not be null");
        this.value = Objects.requireNonNull(value, "value must not be null");
    }

    <T> T use(Function<char[], T> action) {
        Objects.requireNonNull(action, "action must not be null");
        if (destroyed) {
            throw ProviderCredentialException.unavailable();
        }
        return action.apply(value);
    }

    String version() {
        return version;
    }

    boolean destroyed() {
        return destroyed;
    }

    @Override
    public void close() {
        Arrays.fill(value, '\0');
        destroyed = true;
    }

    @Override
    public String toString() {
        return "ResolvedProviderSecret[version=" + version + ", value=***, destroyed=" + destroyed + "]";
    }
}
