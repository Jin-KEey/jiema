package com.apistation.openapi.internal.infrastructure;

import com.apistation.openapi.internal.application.ApiRateLimitDecision;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

@ActiveProfiles("test")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@EnabledIfEnvironmentVariable(
        named = "RUN_REDIS_OPENAPI_RATE_LIMIT_INTEGRATION_TEST",
        matches = "(?i)true")
class OpenApiRateLimitRedisIntegrationTests {

    private static final Duration TEST_WINDOW = Duration.ofMillis(500);

    private final StringRedisTemplate redisTemplate;

    @Autowired
    OpenApiRateLimitRedisIntegrationTests(StringRedisTemplate redisTemplate) {
        this.redisTemplate = redisTemplate;
    }

    @Test
    void realRedisExecutesAtomicPerClientLimitExpiresAndCleansKeys() throws Exception {
        RedisApiRateLimiter limiter = new RedisApiRateLimiter(redisTemplate, TEST_WINDOW);
        Long firstClientId = positiveRandomId();
        Long secondClientId = positiveRandomId();
        String firstKey = limiter.keyFor(firstClientId);
        String secondKey = limiter.keyFor(secondClientId);
        redisTemplate.delete(List.of(firstKey, secondKey));

        try {
            int workers = 20;
            int limit = 5;
            CountDownLatch ready = new CountDownLatch(workers);
            CountDownLatch start = new CountDownLatch(1);
            List<ApiRateLimitDecision> decisions = new ArrayList<>();
            try (ExecutorService executor = Executors.newFixedThreadPool(workers)) {
                List<Future<ApiRateLimitDecision>> futures = new ArrayList<>();
                for (int index = 0; index < workers; index++) {
                    futures.add(executor.submit(() -> {
                        ready.countDown();
                        start.await();
                        return limiter.acquire(firstClientId, limit);
                    }));
                }
                assertTrue(ready.await(10, TimeUnit.SECONDS));
                start.countDown();
                for (Future<ApiRateLimitDecision> future : futures) {
                    decisions.add(future.get(10, TimeUnit.SECONDS));
                }
            }

            assertEquals(limit, decisions.stream().filter(ApiRateLimitDecision::allowed).count());
            assertEquals(workers - limit,
                    decisions.stream().filter(decision -> !decision.allowed()).count());
            assertTrue(decisions.stream().allMatch(decision -> decision.limit() == limit));
            assertTrue(decisions.stream().allMatch(decision -> decision.retryAfterSeconds() == 1));
            assertEquals(Integer.toString(workers), redisTemplate.opsForValue().get(firstKey));
            Long ttl = redisTemplate.getExpire(firstKey, TimeUnit.MILLISECONDS);
            assertNotNull(ttl);
            assertTrue(ttl > 0 && ttl <= TEST_WINDOW.toMillis());

            ApiRateLimitDecision isolated = limiter.acquire(secondClientId, 1);
            assertTrue(isolated.allowed());
            assertEquals(0, isolated.remaining());

            Thread.sleep(TEST_WINDOW.toMillis() + 150);
            ApiRateLimitDecision recovered = limiter.acquire(firstClientId, limit);
            assertTrue(recovered.allowed());
            assertEquals(limit - 1, recovered.remaining());
        } finally {
            redisTemplate.delete(List.of(firstKey, secondKey));
        }

        assertFalse(Boolean.TRUE.equals(redisTemplate.hasKey(firstKey)));
        assertFalse(Boolean.TRUE.equals(redisTemplate.hasKey(secondKey)));
    }

    private static long positiveRandomId() {
        long candidate = UUID.randomUUID().getMostSignificantBits() & Long.MAX_VALUE;
        return candidate == 0 ? 1 : candidate;
    }
}
