package com.apistation.database;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

@ActiveProfiles("test")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@EnabledIfEnvironmentVariable(named = "RUN_REDIS_INTEGRATION_TEST", matches = "true")
class RedisConnectionIntegrationTests {

    private static final Duration TEST_KEY_TTL = Duration.ofSeconds(30);

    private final StringRedisTemplate redisTemplate;

    @Autowired
    RedisConnectionIntegrationTests(StringRedisTemplate redisTemplate) {
        this.redisTemplate = redisTemplate;
    }

    @Test
    void redisSupportsWriteReadExpireAndDelete() {
        String key = "api-station:test:connection:" + UUID.randomUUID();
        String value = "connected";

        try {
            redisTemplate.opsForValue().set(key, value, TEST_KEY_TTL);

            assertEquals(value, redisTemplate.opsForValue().get(key));
            Long remainingTtl = redisTemplate.getExpire(key, TimeUnit.SECONDS);
            assertNotNull(remainingTtl);
            assertTrue(remainingTtl > 0 && remainingTtl <= TEST_KEY_TTL.toSeconds());
        } finally {
            redisTemplate.delete(key);
        }

        assertFalse(Boolean.TRUE.equals(redisTemplate.hasKey(key)));
    }
}
