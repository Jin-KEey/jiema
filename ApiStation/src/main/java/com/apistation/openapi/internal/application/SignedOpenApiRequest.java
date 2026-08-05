package com.apistation.openapi.internal.application;

public record SignedOpenApiRequest(
        String clientId,
        String timestamp,
        String nonce,
        String algorithm,
        String signature,
        String sourceIp,
        CanonicalOpenApiRequest canonicalRequest) {
}
