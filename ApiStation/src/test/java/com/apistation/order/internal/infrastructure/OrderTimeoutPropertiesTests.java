package com.apistation.order.internal.infrastructure;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;

import java.time.Duration;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OrderTimeoutPropertiesTests {

    @Test
    void suppliesBoundedDefaults() {
        OrderTimeoutProperties properties =
                new OrderTimeoutProperties(null, null, null, null, null);

        assertTrue(properties.enabled());
        assertEquals(Duration.ofSeconds(10), properties.initialDelay());
        assertEquals(Duration.ofSeconds(30), properties.fixedDelay());
        assertEquals(50, properties.batchSize());
        assertEquals(500, properties.maxPerRun());
    }

    @Test
    void rejectsUnsafeSchedulingAndBatchValues() {
        assertThrows(IllegalArgumentException.class, () -> new OrderTimeoutProperties(
                true, Duration.ofSeconds(-1), Duration.ofSeconds(1), 1, 1));
        assertThrows(IllegalArgumentException.class, () -> new OrderTimeoutProperties(
                true, Duration.ZERO, Duration.ZERO, 1, 1));
        assertThrows(IllegalArgumentException.class, () -> new OrderTimeoutProperties(
                true, Duration.ZERO, Duration.ofSeconds(1), 501, 1));
        assertThrows(IllegalArgumentException.class, () -> new OrderTimeoutProperties(
                true, Duration.ZERO, Duration.ofSeconds(1), 1, 10_001));
    }

    @Test
    void bindsExternalValuesWithRelaxedConfigurationNames() {
        OrderTimeoutProperties properties = new Binder(new MapConfigurationPropertySource(Map.of(
                "apistation.order.timeout.enabled", "false",
                "apistation.order.timeout.initial-delay", "3s",
                "apistation.order.timeout.fixed-delay", "45s",
                "apistation.order.timeout.batch-size", "25",
                "apistation.order.timeout.max-per-run", "250")))
                .bind("apistation.order.timeout", OrderTimeoutProperties.class)
                .orElseThrow(AssertionError::new);

        assertEquals(false, properties.enabled());
        assertEquals(Duration.ofSeconds(3), properties.initialDelay());
        assertEquals(Duration.ofSeconds(45), properties.fixedDelay());
        assertEquals(25, properties.batchSize());
        assertEquals(250, properties.maxPerRun());
    }
}
