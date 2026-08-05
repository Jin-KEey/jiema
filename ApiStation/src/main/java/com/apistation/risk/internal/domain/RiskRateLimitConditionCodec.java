package com.apistation.risk.internal.domain;

public interface RiskRateLimitConditionCodec {

    String encode(RiskRateLimitCondition condition);

    RiskRateLimitCondition decode(String encoded);
}
