package com.apistation.provider.internal.infrastructure;

import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LubanProviderPropertiesTests {

    @Test
    void disabledConfigurationUsesSafeTransportDefaults() {
        LubanProviderProperties properties = new LubanProviderProperties(
                false, null, null, null, null, null, null, null);

        assertFalse(properties.enabled());
        assertEquals(Duration.ofSeconds(3), properties.connectTimeout());
        assertEquals(Duration.ofSeconds(8), properties.requestTimeout());
        assertEquals(64 * 1024, properties.maxResponseBytes());
        assertEquals(Duration.ofSeconds(5), properties.retryAfter());
    }

    @Test
    void enabledConfigurationRequiresConfirmedCurrencyAndAllocationTtl() {
        assertThrows(IllegalArgumentException.class, () -> new LubanProviderProperties(
                true, null, null, null, null, null, "CNY", null));
        assertThrows(IllegalArgumentException.class, () -> new LubanProviderProperties(
                true, null, null, null, null, Duration.ofMinutes(15), null, null));

        LubanProviderProperties properties = new LubanProviderProperties(
                true, null, null, null, null, Duration.ofMinutes(15), "cny", null);
        assertTrue(properties.enabled());
        assertEquals("CNY", properties.currency());
    }

    @Test
    void unsafeTimeoutAndResponseLimitsAreRejected() {
        assertThrows(IllegalArgumentException.class, () -> new LubanProviderProperties(
                false, Duration.ofMillis(50), null, null, null, null, null, null));
        assertThrows(IllegalArgumentException.class, () -> new LubanProviderProperties(
                false, null, Duration.ofMinutes(2), null, null, null, null, null));
        assertThrows(IllegalArgumentException.class, () -> new LubanProviderProperties(
                false, null, null, 1024 * 1024 + 1, null, null, null, null));
    }
}
