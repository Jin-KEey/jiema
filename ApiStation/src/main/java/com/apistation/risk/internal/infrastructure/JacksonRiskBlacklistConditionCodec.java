package com.apistation.risk.internal.infrastructure;

import com.apistation.risk.internal.domain.RiskBlacklistCondition;
import com.apistation.risk.internal.domain.RiskBlacklistConditionCodec;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

@Component
class JacksonRiskBlacklistConditionCodec implements RiskBlacklistConditionCodec {

    private final ObjectMapper objectMapper;

    JacksonRiskBlacklistConditionCodec(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    @Override
    public String encode(RiskBlacklistCondition condition) {
        try {
            return objectMapper.writeValueAsString(condition);
        } catch (RuntimeException exception) {
            throw new IllegalStateException("Unable to encode risk blacklist condition", exception);
        }
    }

    @Override
    public RiskBlacklistCondition decode(String encoded) {
        try {
            return objectMapper.readValue(encoded, RiskBlacklistCondition.class);
        } catch (RuntimeException exception) {
            throw new IllegalStateException("Unable to decode risk blacklist condition", exception);
        }
    }
}
