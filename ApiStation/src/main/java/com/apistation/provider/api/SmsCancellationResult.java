package com.apistation.provider.api;

import java.time.Instant;

/** 取消或释放号码申请的结果。 */
public record SmsCancellationResult(
        String providerCode,
        String externalAllocationId,
        SmsCancellationStatus status,
        Instant observedAt
) {

    public SmsCancellationResult {
        providerCode = SmsProviderContractRules.providerCode(providerCode);
        externalAllocationId = SmsProviderContractRules.identifier(
                externalAllocationId, "externalAllocationId", 128);
        status = SmsProviderContractRules.required(status, "status");
        observedAt = SmsProviderContractRules.required(observedAt, "observedAt");
    }
}
