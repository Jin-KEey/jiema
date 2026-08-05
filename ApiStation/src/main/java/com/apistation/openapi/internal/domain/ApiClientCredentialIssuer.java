package com.apistation.openapi.internal.domain;

public interface ApiClientCredentialIssuer {

    IssuedApiClientCredential issueForNewClient(Long userId);

    IssuedApiClientCredential issueForExistingClient(Long userId, String clientId);
}

