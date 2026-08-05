package com.apistation.openapi.internal.domain;

import java.util.Objects;

public record IssuedApiClientCredential(
        String clientId,
        String clientSecret,
        ApiClientCredentialMaterial material) {

    public IssuedApiClientCredential {
        clientId = requireText(clientId, "clientId");
        clientSecret = requireText(clientSecret, "clientSecret");
        Objects.requireNonNull(material, "material must not be null");
    }

    @Override
    public String toString() {
        return "IssuedApiClientCredential[clientId=" + clientId + ", clientSecret=***, material=***]";
    }

    private static String requireText(String value, String name) {
        Objects.requireNonNull(value, name + " must not be null");
        if (value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        return value;
    }
}

