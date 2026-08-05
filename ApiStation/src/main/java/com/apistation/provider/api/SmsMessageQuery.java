package com.apistation.provider.api;

import java.time.Instant;

/** 短信拉取请求；使用本地时间游标，避免向业务层暴露上游分页字段。 */
public record SmsMessageQuery(
        String requestId,
        String orderNo,
        String externalAllocationId,
        Instant receivedAfter,
        int limit
) {

    public SmsMessageQuery {
        requestId = SmsProviderContractRules.identifier(requestId, "requestId", 128);
        orderNo = SmsProviderContractRules.identifier(orderNo, "orderNo", 64);
        externalAllocationId = SmsProviderContractRules.identifier(
                externalAllocationId, "externalAllocationId", 128);
        limit = SmsProviderContractRules.range(limit, "limit", 1, 100);
    }
}
