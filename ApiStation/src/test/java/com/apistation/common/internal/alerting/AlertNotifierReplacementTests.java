package com.apistation.common.internal.alerting;

import com.apistation.common.api.alerting.AlertNotifier;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.env.MapPropertySource;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

class AlertNotifierReplacementTests {

    @Test
    void deploymentCanReplaceDefaultNotifierWithoutAddingAnotherSender() {
        AlertNotifier replacement = notification -> {
        };
        try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext()) {
            context.getEnvironment().getPropertySources().addFirst(new MapPropertySource(
                    "alert-test", Map.of("apistation.alerting.enabled", "true")));
            context.registerBean(SimpleMeterRegistry.class, SimpleMeterRegistry::new);
            context.registerBean(AlertingProperties.class, () -> new AlertingProperties(
                    true, null, null, null, null, null, null, null, null, null));
            context.registerBean(AlertNotifier.class, () -> replacement);
            context.register(AlertingConfiguration.class);
            context.refresh();

            assertEquals(1, context.getBeansOfType(AlertNotifier.class).size());
            assertSame(replacement, context.getBean(AlertNotifier.class));
        }
    }
}
