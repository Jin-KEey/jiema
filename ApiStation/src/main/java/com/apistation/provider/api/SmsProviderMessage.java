package com.apistation.provider.api;

import java.time.Instant;

/** 归一化短信；短信正文可能含验证码，禁止写入日志。 */
public record SmsProviderMessage(
        String providerCode,
        String externalAllocationId,
        String externalMessageId,
        String content,
        Instant receivedAt
) {

    public SmsProviderMessage {
        providerCode = SmsProviderContractRules.providerCode(providerCode);
        externalAllocationId = SmsProviderContractRules.identifier(
                externalAllocationId, "externalAllocationId", 128);
        externalMessageId = SmsProviderContractRules.identifier(externalMessageId, "externalMessageId", 128);
        content = SmsProviderContractRules.sensitiveText(content, "content", 4096);
        receivedAt = SmsProviderContractRules.required(receivedAt, "receivedAt");
    }

    @Override
    public String toString() {
        return "SmsProviderMessage[providerCode=" + providerCode
                + ", externalAllocationId=" + externalAllocationId
                + ", externalMessageId=" + externalMessageId
                + ", content=***, receivedAt=" + receivedAt + "]";
    }
}
