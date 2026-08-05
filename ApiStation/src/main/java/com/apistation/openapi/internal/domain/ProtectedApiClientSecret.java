package com.apistation.openapi.internal.domain;

import java.util.Objects;

public record ProtectedApiClientSecret(String ciphertext, String keyVersion) {

    public ProtectedApiClientSecret {
        ciphertext = requireText(ciphertext, "ciphertext");
        keyVersion = requireText(keyVersion, "keyVersion");
    }

    @Override
    public String toString() {
        return "ProtectedApiClientSecret[ciphertext=***, keyVersion=" + keyVersion + "]";
    }

    private static String requireText(String value, String name) {
        Objects.requireNonNull(value, name + " must not be null");
        if (value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        return value;
    }
}

