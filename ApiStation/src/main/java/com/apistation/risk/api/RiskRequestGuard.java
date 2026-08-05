package com.apistation.risk.api;

public interface RiskRequestGuard {

    RiskGuardDecision evaluate(RiskRequestContext context);
}
