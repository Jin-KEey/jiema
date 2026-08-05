package com.apistation.risk.internal.infrastructure;

import com.apistation.auth.api.AuthenticatedRequestFilterProvider;
import com.apistation.common.api.observability.OperationalMetrics;
import com.apistation.risk.api.RiskRequestGuard;
import com.apistation.risk.internal.application.RiskCounter;
import com.apistation.risk.internal.application.RiskBlacklistQueryService;
import com.apistation.risk.internal.application.RiskEventWriterService;
import com.apistation.risk.internal.application.RiskRateLimitService;
import com.apistation.risk.internal.application.RiskRuleQueryService;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.core.StringRedisTemplate;
import tools.jackson.databind.ObjectMapper;

@Configuration(proxyBeanMethods = false)
class RiskRateLimitConfiguration {

    @Bean
    @ConditionalOnProperty(
            prefix = "apistation.risk.rate-limit",
            name = "enabled",
            havingValue = "true")
    RiskCounter redisRiskCounter(StringRedisTemplate redisTemplate) {
        return new RedisRiskCounter(redisTemplate);
    }

    @Bean
    @ConditionalOnProperty(
            prefix = "apistation.risk.rate-limit",
            name = "enabled",
            havingValue = "true")
    RiskRequestGuard riskRequestGuard(
            RiskBlacklistQueryService blacklistQueryService,
            RiskRuleQueryService ruleQueryService,
            RiskCounter riskCounter,
            RiskEventWriterService eventWriterService,
            OperationalMetrics operationalMetrics) {
        return new RiskRateLimitService(
                blacklistQueryService, ruleQueryService, riskCounter,
                eventWriterService, operationalMetrics);
    }

    @Bean
    @ConditionalOnProperty(
            prefix = "apistation.risk.rate-limit",
            name = "enabled",
            havingValue = "true")
    AuthenticatedRequestFilterProvider riskAuthenticatedRequestFilterProvider(
            RiskRequestGuard requestGuard,
            ObjectMapper objectMapper) {
        return () -> new WebsiteRiskRateLimitFilter(requestGuard, objectMapper);
    }
}
