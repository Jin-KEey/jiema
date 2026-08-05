package com.apistation.provider.api;

/** 取消或释放号码申请所需的本地关联信息。 */
public record SmsCancellationRequest(
        String requestId,
        String orderNo,
        String externalAllocationId
) {

    public SmsCancellationRequest {
        requestId = SmsProviderContractRules.identifier(requestId, "requestId", 128);
        orderNo = SmsProviderContractRules.identifier(orderNo, "orderNo", 64);
        externalAllocationId = SmsProviderContractRules.identifier(
                externalAllocationId, "externalAllocationId", 128);
    }
}
