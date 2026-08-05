package com.apistation.openapi.internal.infrastructure;

import com.apistation.openapi.internal.application.ApiRateLimiter;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.core.StringRedisTemplate;

@Configuration(proxyBeanMethods = false)
class OpenApiTrafficConfiguration {

    @Bean
    @ConditionalOnProperty(
            prefix = "apistation.openapi.traffic",
            name = "rate-limit-enabled",
            havingValue = "true")
    ApiRateLimiter redisApiRateLimiter(StringRedisTemplate redisTemplate) {
        return new RedisApiRateLimiter(redisTemplate);
    }
}
