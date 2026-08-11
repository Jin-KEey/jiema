package com.apistation.auth.internal.infrastructure;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.session.data.redis.config.annotation.web.http.EnableRedisHttpSession;

/**
 * Keep authenticated browser sessions available across backend restarts in production.
 * The test and local profiles explicitly keep the standard servlet session.
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "spring.session.store-type", havingValue = "redis")
@EnableRedisHttpSession(
        maxInactiveIntervalInSeconds = 30 * 24 * 60 * 60,
        redisNamespace = "apistation:session")
class RedisHttpSessionConfiguration {
}
