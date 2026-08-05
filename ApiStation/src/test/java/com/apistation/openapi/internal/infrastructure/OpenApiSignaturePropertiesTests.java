package com.apistation.openapi.internal.infrastructure;

import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class OpenApiSignaturePropertiesTests {

    @Test
    void appliesSecureDefaults() {
        OpenApiSignatureProperties properties = new OpenApiSignatureProperties(
                true, null, null, null, null);

        assertEquals(Duration.ofMinutes(5), properties.allowedClockSkew());
        assertEquals(Duration.ofMinutes(15), properties.nonceRetention());
        assertEquals(1_048_576, properties.maxBodyBytes());
        assertEquals(1_000, properties.cleanupBatchSize());
    }

    @Test
    void rejectsUnsafeTimeAndResourceBounds() {
        assertThrows(IllegalArgumentException.class, () -> new OpenApiSignatureProperties(
                true, Duration.ZERO, Duration.ofMinutes(15), 1024, 100));
        assertThrows(IllegalArgumentException.class, () -> new OpenApiSignatureProperties(
                true, Duration.ofMinutes(5), Duration.ofMinutes(9), 1024, 100));
        assertThrows(IllegalArgumentException.class, () -> new OpenApiSignatureProperties(
                true, Duration.ofMinutes(5), Duration.ofMinutes(15), 0, 100));
        assertThrows(IllegalArgumentException.class, () -> new OpenApiSignatureProperties(
                true, Duration.ofMinutes(5), Duration.ofMinutes(15), 1024, 0));
    }
}
