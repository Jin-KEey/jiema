package com.apistation.openapi.internal.application;

import java.util.Objects;

public record ApiClientSecretIssueResult(ApiClientItem client, String clientSecret) {

    public ApiClientSecretIssueResult {
        Objects.requireNonNull(client, "client must not be null");
        if (clientSecret == null || clientSecret.isBlank()) {
            throw new IllegalArgumentException("clientSecret must not be blank");
        }
    }

    @Override
    public String toString() {
        return "ApiClientSecretIssueResult[client=" + client + ", clientSecret=***]";
    }
}

