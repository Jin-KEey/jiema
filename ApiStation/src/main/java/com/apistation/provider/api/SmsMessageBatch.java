package com.apistation.provider.api;

import java.time.Instant;
import java.util.List;

/** 一次短信拉取的归一化结果，不携带上游原始响应或分页对象。 */
public record SmsMessageBatch(
        String providerCode,
        String externalAllocationId,
        List<SmsProviderMessage> messages,
        Instant pulledAt,
        boolean moreAvailable
) {

    public SmsMessageBatch {
        providerCode = SmsProviderContractRules.providerCode(providerCode);
        externalAllocationId = SmsProviderContractRules.identifier(
                externalAllocationId, "externalAllocationId", 128);
        messages = List.copyOf(SmsProviderContractRules.required(messages, "messages"));
        pulledAt = SmsProviderContractRules.required(pulledAt, "pulledAt");
        for (SmsProviderMessage message : messages) {
            if (!providerCode.equals(message.providerCode())
                    || !externalAllocationId.equals(message.externalAllocationId())) {
                throw new IllegalArgumentException("messages 必须属于当前供应商和号码申请");
            }
        }
    }
}
