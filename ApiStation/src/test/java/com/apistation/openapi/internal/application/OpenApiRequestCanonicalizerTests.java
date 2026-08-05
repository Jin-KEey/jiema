package com.apistation.openapi.internal.application;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class OpenApiRequestCanonicalizerTests {

    @Test
    void canonicalizesMethodQueryEncodingAndBodyDeterministically() {
        CanonicalOpenApiRequest first = OpenApiRequestCanonicalizer.canonicalize(
                "get",
                "/open-api/v1/ping",
                "z=%E4%B8%AD%E6%96%87&a=hello+world&a=first",
                "body".getBytes(StandardCharsets.UTF_8),
                "1770000000",
                "nonce_1234567890",
                "client_12345678");
        CanonicalOpenApiRequest second = OpenApiRequestCanonicalizer.canonicalize(
                "GET",
                "/open-api/v1/ping",
                "a=first&a=hello%2Bworld&z=%e4%b8%ad%e6%96%87",
                "body".getBytes(StandardCharsets.UTF_8),
                "1770000000",
                "nonce_1234567890",
                "client_12345678");

        assertEquals(first, second);
        assertEquals("a=first&a=hello%2Bworld&z=%E4%B8%AD%E6%96%87",
                first.value().lines().toList().get(3));
        assertEquals(64, first.requestHash().length());
    }

    @Test
    void bodyTimestampNonceAndClientAreCovered() {
        CanonicalOpenApiRequest baseline = canonical("body", "1770000000", "nonce_1234567890", "client_12345678");

        assertNotEquals(baseline, canonical("changed", "1770000000", "nonce_1234567890", "client_12345678"));
        assertNotEquals(baseline, canonical("body", "1770000001", "nonce_1234567890", "client_12345678"));
        assertNotEquals(baseline, canonical("body", "1770000000", "nonce_0987654321", "client_12345678"));
        assertNotEquals(baseline, canonical("body", "1770000000", "nonce_1234567890", "client_87654321"));
    }

    @Test
    void rejectsAmbiguousOrMalformedTargets() {
        assertThrows(IllegalArgumentException.class, () -> OpenApiRequestCanonicalizer.canonicalize(
                "GET", "/api/v1/ping", null, new byte[0],
                "1770000000", "nonce_1234567890", "client_12345678"));
        assertThrows(IllegalArgumentException.class, () -> OpenApiRequestCanonicalizer.canonicalize(
                "GET", "/open-api/v1/ping", "a=%GG", new byte[0],
                "1770000000", "nonce_1234567890", "client_12345678"));
        assertThrows(IllegalArgumentException.class, () -> OpenApiRequestCanonicalizer.canonicalize(
                "GET", "/open-api/v1/ping", "a=1&&b=2", new byte[0],
                "1770000000", "nonce_1234567890", "client_12345678"));
    }

    private static CanonicalOpenApiRequest canonical(
            String body,
            String timestamp,
            String nonce,
            String clientId) {
        return OpenApiRequestCanonicalizer.canonicalize(
                "GET",
                "/open-api/v1/ping",
                null,
                body.getBytes(StandardCharsets.UTF_8),
                timestamp,
                nonce,
                clientId);
    }
}
