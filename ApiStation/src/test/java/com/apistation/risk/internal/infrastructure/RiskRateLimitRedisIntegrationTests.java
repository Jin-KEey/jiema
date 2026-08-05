package com.apistation.risk.internal.infrastructure;

import com.apistation.risk.internal.application.RiskCounterDecision;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.context.ActiveProfiles;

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
        named = "RUN_REDIS_RISK_RATE_LIMIT_INTEGRATION_TEST",
        matches = "(?i)true")
class RiskRateLimitRedisIntegrationTests {

    private final StringRedisTemplate redisTemplate;

    @Autowired
    RiskRateLimitRedisIntegrationTests(StringRedisTemplate redisTemplate) {
        this.redisTemplate = redisTemplate;
    }

    @Test
    void realRedisCountsConcurrentRequestsAtomicallyIsolatesSubjectsAndExpires() throws Exception {
        RedisRiskCounter counter = new RedisRiskCounter(redisTemplate);
        long ruleId = positiveRandomId();
        String firstHash = hash('a');
        String secondHash = hash('b');
        String firstKey = counter.keyFor(ruleId, firstHash);
        String secondKey = counter.keyFor(ruleId, secondHash);
        redisTemplate.delete(List.of(firstKey, secondKey));
        try {
            int workers = 20;
            int limit = 5;
            CountDownLatch ready = new CountDownLatch(workers);
            CountDownLatch start = new CountDownLatch(1);
            List<RiskCounterDecision> decisions = new ArrayList<>();
            try (ExecutorService executor = Executors.newFixedThreadPool(workers)) {
                List<Future<RiskCounterDecision>> futures = new ArrayList<>();
                for (int index = 0; index < workers; index++) {
                    futures.add(executor.submit(() -> {
                        ready.countDown();
                        start.await();
                        return counter.acquire(ruleId, firstHash, limit, 1);
                    }));
                }
                assertTrue(ready.await(10, TimeUnit.SECONDS));
                start.countDown();
                for (Future<RiskCounterDecision> future : futures) {
                    decisions.add(future.get(10, TimeUnit.SECONDS));
                }
            }
            assertEquals(limit, decisions.stream().filter(RiskCounterDecision::allowed).count());
            assertEquals(workers - limit,
                    decisions.stream().filter(decision -> !decision.allowed()).count());
            assertEquals(Integer.toString(workers), redisTemplate.opsForValue().get(firstKey));
            Long ttl = redisTemplate.getExpire(firstKey, TimeUnit.MILLISECONDS);
            assertNotNull(ttl);
            assertTrue(ttl > 0 && ttl <= 1_000);
            assertTrue(counter.acquire(ruleId, secondHash, 1, 1).allowed());

            Thread.sleep(1_150);
            assertTrue(counter.acquire(ruleId, firstHash, limit, 1).allowed());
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

    private static String hash(char value) {
        return "sha256:" + String.valueOf(value).repeat(64);
    }
}
