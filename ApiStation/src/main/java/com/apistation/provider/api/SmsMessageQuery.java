package com.apistation.provider.api;

import java.time.Instant;

/** 短信拉取请求；使用本地时间游标，避免向业务层暴露上游分页字段。 */
public record SmsMessageQuery(
        String requestId,
        String orderNo,
        String externalAllocationId,
        Instant receivedAfter,
        int limit,
        SmsProductMode productType,
        String receptionKeyword
) {

    public SmsMessageQuery {
        requestId = SmsProviderContractRules.identifier(requestId, "requestId", 128);
        orderNo = SmsProviderContractRules.identifier(orderNo, "orderNo", 64);
        externalAllocationId = SmsProviderContractRules.identifier(
                externalAllocationId, "externalAllocationId", 128);
        limit = SmsProviderContractRules.range(limit, "limit", 1, 100);
        productType = SmsProviderContractRules.required(productType, "productType");
        if (productType == SmsProductMode.GENERAL_SMS) {
            receptionKeyword = SmsProviderContractRules.identifier(
                    receptionKeyword, "receptionKeyword", 128);
        } else if (receptionKeyword != null && !receptionKeyword.isBlank()) {
            throw new IllegalArgumentException("receptionKeyword is unsupported");
        } else {
            receptionKeyword = null;
        }
    }

    public SmsMessageQuery(
            String requestId, String orderNo, String externalAllocationId,
            Instant receivedAfter, int limit) {
        this(requestId, orderNo, externalAllocationId, receivedAfter, limit,
                SmsProductMode.VERIFICATION_CODE, null);
    }
}
