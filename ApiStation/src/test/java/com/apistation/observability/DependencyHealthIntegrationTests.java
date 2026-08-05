package com.apistation.observability;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthContributor;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.boot.health.contributor.ReactiveHealthContributor;
import org.springframework.boot.health.contributor.Status;
import org.springframework.boot.health.registry.HealthContributorRegistry;
import org.springframework.boot.health.registry.ReactiveHealthContributorRegistry;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.data.redis.connection.RedisConnectionFactory;

import java.util.Arrays;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;

@ActiveProfiles("dev")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@EnabledIfEnvironmentVariable(named = "RUN_DEPENDENCY_HEALTH_INTEGRATION_TEST", matches = "true")
class DependencyHealthIntegrationTests {

    private final HealthContributorRegistry healthContributorRegistry;
    private final ReactiveHealthContributorRegistry reactiveHealthContributorRegistry;
    private final ApplicationContext applicationContext;

    @Autowired
    DependencyHealthIntegrationTests(
            HealthContributorRegistry healthContributorRegistry,
            ReactiveHealthContributorRegistry reactiveHealthContributorRegistry,
            ApplicationContext applicationContext) {
        this.healthContributorRegistry = healthContributorRegistry;
        this.reactiveHealthContributorRegistry = reactiveHealthContributorRegistry;
        this.applicationContext = applicationContext;
    }

    @Test
    void mysqlAndRedisHealthContributorsAreUp() {
        assertHealthIsUp(blockingContributor("db"), "db");
        assertHealthIsUp(redisContributor(), "redis");
    }

    private HealthContributor blockingContributor(String contributorName) {
        HealthContributor contributor = healthContributorRegistry.getContributor(contributorName);
        assertNotNull(contributor, () -> contributorName + " health contributor is missing; " + diagnostics());
        return contributor;
    }

    private HealthContributor redisContributor() {
        HealthContributor blocking = healthContributorRegistry.getContributor("redis");
        if (blocking != null) {
            return blocking;
        }
        ReactiveHealthContributor reactive = reactiveHealthContributorRegistry.getContributor("redis");
        assertNotNull(reactive, () -> "redis health contributor is missing; " + diagnostics());
        return reactive.asHealthContributor();
    }

    private void assertHealthIsUp(HealthContributor contributor, String contributorName) {
        HealthIndicator indicator = assertInstanceOf(HealthIndicator.class, contributor);
        Health health = indicator.health();
        assertEquals(Status.UP, health.getStatus(), () -> contributorName + " health is " + health);
    }

    private String diagnostics() {
        String contributors = healthContributorRegistry.stream()
                .map(entry -> entry.name() + ":" + entry.contributor().getClass().getSimpleName())
                .collect(Collectors.joining(","));
        String connectionFactories = Arrays.toString(
                applicationContext.getBeanNamesForType(RedisConnectionFactory.class));
        String reactiveContributors = reactiveHealthContributorRegistry.stream()
                .map(entry -> entry.name() + ":" + entry.contributor().getClass().getSimpleName())
                .collect(Collectors.joining(","));
        return "contributors=[" + contributors + "], redisConnectionFactories=" + connectionFactories
                + ", reactiveContributors=[" + reactiveContributors + "]";
    }
}
