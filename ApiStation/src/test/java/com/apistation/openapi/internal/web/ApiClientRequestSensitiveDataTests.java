package com.apistation.openapi.internal.web;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ApiClientRequestSensitiveDataTests {

    private static final String PASSWORD = "SyntheticRequestPassword123!";

    @Test
    void highRiskRequestRepresentationsExposeOnlyTheRedactionMarker() {
        List<Object> requests = List.of(
                new ApiClientCreateRequest("sensitive client name", 60, null, PASSWORD),
                new ApiClientSecretResetRequest(0, null, "sensitive reset reason", PASSWORD),
                new ApiClientDisableRequest(0, "sensitive disable reason", PASSWORD),
                new ApiClientIpWhitelistUpdateRequest(
                        0,
                        List.of("203.0.113.10"),
                        "sensitive whitelist reason",
                        PASSWORD));

        for (Object request : requests) {
            String representation = request.toString();
            assertTrue(representation.contains("[REDACTED]"));
            assertFalse(representation.contains(PASSWORD));
            assertFalse(representation.contains("sensitive"));
            assertFalse(representation.contains("203.0.113.10"));
        }
    }
}
