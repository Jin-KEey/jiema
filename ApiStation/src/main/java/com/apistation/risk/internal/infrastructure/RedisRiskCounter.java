package com.apistation.risk.internal.infrastructure;

import com.apistation.risk.internal.application.RiskCounter;
import com.apistation.risk.internal.application.RiskCounterDecision;
import com.apistation.risk.internal.application.RiskCounterUnavailableException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;

import java.util.List;

final class RedisRiskCounter implements RiskCounter {

    private static final String KEY_PREFIX = "api-station:risk:rate:v1:";
    private static final DefaultRedisScript<List> ACQUIRE_SCRIPT = new DefaultRedisScript<>("""
            local current = redis.call('INCR', KEYS[1])
            if current == 1 then
                redis.call('PEXPIRE', KEYS[1], ARGV[1])
            end
            local ttl = redis.call('PTTL', KEYS[1])
            return {current, ttl}
            """, List.class);

    private final StringRedisTemplate redisTemplate;

    RedisRiskCounter(StringRedisTemplate redisTemplate) {
        this.redisTemplate = redisTemplate;
    }

    @Override
    public RiskCounterDecision acquire(
            Long ruleId,
            String subjectHash,
            int limit,
            int windowSeconds) {
        if (ruleId == null || ruleId <= 0 || subjectHash == null
                || !subjectHash.matches("sha256:[0-9a-f]{64}")
                || limit < 1 || limit > 10_000
                || windowSeconds < 1 || windowSeconds > 3_600) {
            throw new IllegalArgumentException("risk counter request is invalid");
        }
        try {
            List<?> result = redisTemplate.execute(
                    ACQUIRE_SCRIPT,
                    List.of(keyFor(ruleId, subjectHash)),
                    Long.toString(windowSeconds * 1_000L));
            if (result == null || result.size() != 2) {
                throw new IllegalStateException("Redis risk script returned no result");
            }
            long observed = number(result.get(0));
            long ttlMillis = number(result.get(1));
            if (observed < 1 || ttlMillis < 1 || ttlMillis > windowSeconds * 1_000L) {
                throw new IllegalStateException("Redis risk script returned invalid values");
            }
            long retryAfterSeconds = Math.max(1, (ttlMillis + 999) / 1_000);
            return new RiskCounterDecision(
                    observed <= limit,
                    observed,
                    limit,
                    Math.max(0, limit - observed),
                    retryAfterSeconds);
        } catch (RiskCounterUnavailableException exception) {
            throw exception;
        } catch (RuntimeException exception) {
            throw new RiskCounterUnavailableException(exception);
        }
    }

    String keyFor(Long ruleId, String subjectHash) {
        return KEY_PREFIX + "{" + ruleId + ":" + subjectHash.substring(7) + "}";
    }

    private static long number(Object value) {
        if (value instanceof Number number) {
            return number.longValue();
        }
        throw new IllegalStateException("Redis risk script returned an unexpected type");
    }
}
