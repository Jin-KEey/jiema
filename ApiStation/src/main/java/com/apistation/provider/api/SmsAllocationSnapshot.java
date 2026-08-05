package com.apistation.provider.api;

import java.time.Instant;

/** 供应商侧号码申请状态的一次归一化快照。 */
public record SmsAllocationSnapshot(
        String providerCode,
        String externalAllocationId,
        SmsAllocationStatus status,
        Instant observedAt,
        Instant expiresAt
) {

    public SmsAllocationSnapshot {
        providerCode = SmsProviderContractRules.providerCode(providerCode);
        externalAllocationId = SmsProviderContractRules.identifier(
                externalAllocationId, "externalAllocationId", 128);
        status = SmsProviderContractRules.required(status, "status");
        observedAt = SmsProviderContractRules.required(observedAt, "observedAt");
        expiresAt = SmsProviderContractRules.required(expiresAt, "expiresAt");
    }
}
