package com.apistation.risk.internal.domain;

public interface RiskBlacklistConditionCodec {

    String encode(RiskBlacklistCondition condition);

    RiskBlacklistCondition decode(String value);
}
