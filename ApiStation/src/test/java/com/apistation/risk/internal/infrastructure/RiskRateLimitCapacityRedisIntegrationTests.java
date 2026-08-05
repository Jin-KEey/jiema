package com.apistation.risk.internal.infrastructure;

import com.apistation.performance.CapacityReportWriter;
import com.apistation.performance.ConcurrentLoadRunner;
import com.apistation.performance.LoadProfile;
import com.apistation.performance.LoadResult;
import com.apistation.risk.internal.application.RiskCounterDecision;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.LongAdder;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

@ActiveProfiles("test")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@EnabledIfEnvironmentVariable(named = "RUN_REDIS_CAPACITY_BASELINE", matches = "(?i)true")
class RiskRateLimitCapacityRedisIntegrationTests {

    private static final int DEFAULT_OPERATIONS = 5_000;
    private static final int DEFAULT_CONCURRENCY = 64;
    private static final int DEFAULT_LIMIT = 1_000;
    private static final int ISOLATED_SUBJECTS = 100;
    private static final int ISOLATED_OPERATIONS = 2_000;
    private static final int WINDOW_SECONDS = 30;

    private final StringRedisTemplate redisTemplate;

    @Autowired
    RiskRateLimitCapacityRedisIntegrationTests(StringRedisTemplate redisTemplate) {
        this.redisTemplate = redisTemplate;
    }

    @Test
    void realRedisCapacityBaselinePreservesAtomicLimitAndSubjectIsolation() throws Exception {
        CapacityReportWriter.deleteExisting("p7-006-redis-risk.json");
        int operations = environmentInt("P7006_REDIS_OPERATIONS", DEFAULT_OPERATIONS, 2_000, 50_000);
        int concurrency = environmentInt("P7006_REDIS_CONCURRENCY", DEFAULT_CONCURRENCY, 2, 256);
        concurrency = Math.min(concurrency, operations);
        int limit = Math.min(DEFAULT_LIMIT, operations / 2);
        RedisRiskCounter counter = new RedisRiskCounter(redisTemplate);
        long ruleId = positiveRandomId();
        String hotSubjectHash = "sha256:" + "a".repeat(64);
        List<String> isolatedHashes = IntStream.range(0, ISOLATED_SUBJECTS)
                .mapToObj(RiskRateLimitCapacityRedisIntegrationTests::subjectHash)
                .toList();
        List<String> keys = new ArrayList<>();
        keys.add(counter.keyFor(ruleId, hotSubjectHash));
        isolatedHashes.stream().map(hash -> counter.keyFor(ruleId, hash)).forEach(keys::add);
        redisTemplate.delete(keys);

        try {
            LongAdder allowed = new LongAdder();
            LongAdder rejected = new LongAdder();
            LoadProfile hotProfile = profile("risk-redis-hot-key", operations, concurrency);
            LoadResult hotResult = ConcurrentLoadRunner.run(hotProfile, index -> {
                RiskCounterDecision decision = counter.acquire(
                        ruleId, hotSubjectHash, limit, WINDOW_SECONDS);
                if (decision.allowed()) {
                    allowed.increment();
                } else {
                    rejected.increment();
                }
            });
            ConcurrentLoadRunner.assertMeets(hotProfile, hotResult);
            assertEquals(limit, allowed.sum());
            assertEquals(operations - limit, rejected.sum());
            assertEquals(Integer.toString(operations), redisTemplate.opsForValue().get(keys.getFirst()));
            Long hotTtlMillis = redisTemplate.getExpire(keys.getFirst(), TimeUnit.MILLISECONDS);
            assertNotNull(hotTtlMillis);
            assertTrue(hotTtlMillis > 0 && hotTtlMillis <= Duration.ofSeconds(WINDOW_SECONDS).toMillis());

            LoadProfile isolatedProfile = profile("risk-redis-subject-isolation", ISOLATED_OPERATIONS, concurrency);
            LoadResult isolatedResult = ConcurrentLoadRunner.run(isolatedProfile, index -> {
                String subjectHash = isolatedHashes.get(index % ISOLATED_SUBJECTS);
                RiskCounterDecision decision = counter.acquire(
                        ruleId, subjectHash, 10_000, WINDOW_SECONDS);
                if (!decision.allowed()) {
                    throw new IllegalStateException("isolated subject was unexpectedly limited");
                }
            });
            ConcurrentLoadRunner.assertMeets(isolatedProfile, isolatedResult);
            for (int index = 1; index < keys.size(); index++) {
                assertEquals(Integer.toString(ISOLATED_OPERATIONS / ISOLATED_SUBJECTS),
                        redisTemplate.opsForValue().get(keys.get(index)));
            }

            Map<String, Object> environment = safeEnvironment();
            environment.put("redisVersion", redisVersion());
            environment.put("hotKeyProfile", safeProfile(hotProfile));
            environment.put("subjectIsolationProfile", safeProfile(isolatedProfile));
            Map<String, Object> invariants = new LinkedHashMap<>();
            invariants.put("exactAllowedAndRejectedCounts", true);
            invariants.put("atomicCounterEqualsOperations", true);
            invariants.put("ttlBoundedByConfiguredWindow", true);
            invariants.put("subjectCountersRemainIsolated", true);
            Path report = CapacityReportWriter.write(
                    "p7-006-redis-risk.json",
                    "REDIS",
                    environment,
                    List.of(hotResult, isolatedResult),
                    invariants);
            assertTrue(Files.isRegularFile(report));
        } finally {
            redisTemplate.delete(keys);
        }

        assertTrue(keys.stream().noneMatch(key -> Boolean.TRUE.equals(redisTemplate.hasKey(key))));
    }

    private String redisVersion() {
        String version = redisTemplate.execute((RedisCallback<String>) connection -> {
            Properties info = connection.serverCommands().info("server");
            return info == null ? null : info.getProperty("redis_version");
        });
        assertNotNull(version);
        assertFalse(version.isBlank());
        return version;
    }

    private static LoadProfile profile(String scenario, int operations, int concurrency) {
        return new LoadProfile(
                scenario,
                0,
                operations,
                Math.min(concurrency, operations),
                200.0,
                Duration.ofMillis(500),
                Duration.ofMillis(1_500),
                0.0);
    }

    private static Map<String, Object> safeEnvironment() {
        Map<String, Object> environment = new LinkedHashMap<>();
        environment.put("baselineScope", "LOCAL_REPRODUCIBLE_NOT_PRODUCTION_CAPACITY");
        environment.put("javaVersion", Runtime.version().toString());
        environment.put("os", System.getProperty("os.name") + " " + System.getProperty("os.version"));
        environment.put("availableProcessors", Runtime.getRuntime().availableProcessors());
        environment.put("maxHeapBytes", Runtime.getRuntime().maxMemory());
        return environment;
    }

    private static Map<String, Object> safeProfile(LoadProfile profile) {
        return Map.of(
                "operations", profile.operations(),
                "concurrency", profile.concurrency(),
                "minimumThroughputPerSecond", profile.minimumThroughputPerSecond(),
                "maximumP95Millis", profile.maximumP95().toMillis(),
                "maximumP99Millis", profile.maximumP99().toMillis(),
                "maximumErrorRate", profile.maximumErrorRate());
    }

    private static int environmentInt(String name, int defaultValue, int minimum, int maximum) {
        String raw = System.getenv(name);
        if (raw == null || raw.isBlank()) {
            return defaultValue;
        }
        try {
            int value = Integer.parseInt(raw);
            if (value < minimum || value > maximum) {
                throw new IllegalArgumentException(name + " is outside the safe capacity-test range");
            }
            return value;
        } catch (NumberFormatException exception) {
            throw new IllegalArgumentException(name + " must be an integer", exception);
        }
    }

    private static long positiveRandomId() {
        long candidate = UUID.randomUUID().getMostSignificantBits() & Long.MAX_VALUE;
        return candidate == 0 ? 1 : candidate;
    }

    private static String subjectHash(int index) {
        return "sha256:" + String.format("%064x", index + 1L);
    }
}
