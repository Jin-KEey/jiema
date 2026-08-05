package com.apistation.provider.api;

/** 查询号码申请状态所需的本地关联信息。 */
public record SmsAllocationQuery(
        String requestId,
        String orderNo,
        String externalAllocationId
) {

    public SmsAllocationQuery {
        requestId = SmsProviderContractRules.identifier(requestId, "requestId", 128);
        orderNo = SmsProviderContractRules.identifier(orderNo, "orderNo", 64);
        externalAllocationId = SmsProviderContractRules.identifier(
                externalAllocationId, "externalAllocationId", 128);
    }
}
