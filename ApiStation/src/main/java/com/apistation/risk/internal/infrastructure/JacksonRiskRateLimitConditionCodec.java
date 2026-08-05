package com.apistation.risk.internal.infrastructure;

import com.apistation.risk.internal.domain.RiskRateLimitCondition;
import com.apistation.risk.internal.domain.RiskRateLimitConditionCodec;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

@Component
class JacksonRiskRateLimitConditionCodec implements RiskRateLimitConditionCodec {

    private final ObjectMapper objectMapper;

    JacksonRiskRateLimitConditionCodec(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    @Override
    public String encode(RiskRateLimitCondition condition) {
        try {
            return objectMapper.writeValueAsString(condition);
        } catch (RuntimeException exception) {
            throw new IllegalStateException("Unable to encode risk rate-limit condition", exception);
        }
    }

    @Override
    public RiskRateLimitCondition decode(String encoded) {
        try {
            return objectMapper.readValue(encoded, RiskRateLimitCondition.class);
        } catch (RuntimeException exception) {
            throw new IllegalStateException("Unable to decode risk rate-limit condition", exception);
        }
    }
}
