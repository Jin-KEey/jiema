package com.apistation.openapi.internal.infrastructure;

import com.apistation.openapi.internal.application.ApiRateLimitDecision;
import com.apistation.openapi.internal.application.ApiRateLimitUnavailableException;
import com.apistation.openapi.internal.application.ApiRateLimiter;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;

import java.time.Duration;
import java.util.List;

final class RedisApiRateLimiter implements ApiRateLimiter {

    private static final Duration DEFAULT_WINDOW = Duration.ofMinutes(1);
    private static final String KEY_PREFIX = "api-station:openapi:rate:v1:";
    private static final DefaultRedisScript<List> ACQUIRE_SCRIPT = new DefaultRedisScript<>("""
            local current = redis.call('INCR', KEYS[1])
            if current == 1 then
                redis.call('PEXPIRE', KEYS[1], ARGV[1])
            end
            local ttl = redis.call('PTTL', KEYS[1])
            return {current, ttl}
            """, List.class);

    private final StringRedisTemplate redisTemplate;
    private final Duration window;

    RedisApiRateLimiter(StringRedisTemplate redisTemplate) {
        this(redisTemplate, DEFAULT_WINDOW);
    }

    RedisApiRateLimiter(StringRedisTemplate redisTemplate, Duration window) {
        this.redisTemplate = redisTemplate;
        if (window == null || window.isZero() || window.isNegative()
                || window.compareTo(Duration.ofMinutes(1)) > 0) {
            throw new IllegalArgumentException("API rate-limit window is invalid");
        }
        this.window = window;
    }

    @Override
    public ApiRateLimitDecision acquire(Long apiClientId, int limitPerMinute) {
        if (apiClientId == null || apiClientId <= 0
                || limitPerMinute < 1 || limitPerMinute > 10_000) {
            throw new IllegalArgumentException("API rate-limit request is invalid");
        }
        try {
            List<?> result = redisTemplate.execute(
                    ACQUIRE_SCRIPT,
                    List.of(keyFor(apiClientId)),
                    Long.toString(window.toMillis()));
            if (result == null || result.size() != 2) {
                throw new IllegalStateException("Redis rate-limit script returned no result");
            }
            long current = number(result.get(0));
            long ttlMillis = number(result.get(1));
            if (current < 1 || ttlMillis < 1 || ttlMillis > window.toMillis()) {
                throw new IllegalStateException("Redis rate-limit script returned invalid values");
            }
            long retryAfterSeconds = Math.max(1, (ttlMillis + 999) / 1_000);
            return new ApiRateLimitDecision(
                    current <= limitPerMinute,
                    limitPerMinute,
                    Math.max(0, limitPerMinute - current),
                    retryAfterSeconds);
        } catch (ApiRateLimitUnavailableException exception) {
            throw exception;
        } catch (RuntimeException exception) {
            throw new ApiRateLimitUnavailableException(exception);
        }
    }

    String keyFor(Long apiClientId) {
        return KEY_PREFIX + "{" + apiClientId + "}";
    }

    private static long number(Object value) {
        if (value instanceof Number number) {
            return number.longValue();
        }
        throw new IllegalStateException("Redis rate-limit script returned an unexpected type");
    }
}
