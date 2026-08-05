package com.apistation.risk.internal.application;

public interface RiskCounter {

    RiskCounterDecision acquire(
            Long ruleId,
            String subjectHash,
            int limit,
            int windowSeconds);
}
