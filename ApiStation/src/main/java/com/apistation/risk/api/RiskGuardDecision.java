package com.apistation.risk.api;

public record RiskGuardDecision(
        boolean allowed,
        long retryAfterSeconds,
        String eventNo,
        RiskRejectionType rejectionType) {

    public RiskGuardDecision {
        if (allowed) {
            retryAfterSeconds = 0;
            eventNo = null;
            rejectionType = null;
        } else if (retryAfterSeconds < 0 || eventNo == null || eventNo.isBlank()
                || rejectionType == null) {
            throw new IllegalArgumentException("rejected risk decision is invalid");
        }
    }

    public static RiskGuardDecision allow() {
        return new RiskGuardDecision(true, 0, null, null);
    }

    public static RiskGuardDecision reject(long retryAfterSeconds, String eventNo) {
        return new RiskGuardDecision(false, retryAfterSeconds, eventNo, RiskRejectionType.RATE_LIMIT);
    }

    public static RiskGuardDecision rejectBlacklist(String eventNo) {
        return new RiskGuardDecision(false, 0, eventNo, RiskRejectionType.BLACKLIST);
    }
}
