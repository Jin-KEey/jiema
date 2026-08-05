package com.apistation.openapi.internal.domain;

import java.util.Objects;

public record ApiClientCredentialMaterial(
        String secretHash,
        String secretCiphertext,
        String secretKeyVersion) {

    public ApiClientCredentialMaterial {
        secretHash = requireText(secretHash, "secretHash");
        secretCiphertext = requireText(secretCiphertext, "secretCiphertext");
        secretKeyVersion = requireText(secretKeyVersion, "secretKeyVersion");
    }

    @Override
    public String toString() {
        return "ApiClientCredentialMaterial[secretHash=***, secretCiphertext=***, secretKeyVersion="
                + secretKeyVersion + "]";
    }

    private static String requireText(String value, String name) {
        Objects.requireNonNull(value, name + " must not be null");
        if (value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        return value;
    }
}

