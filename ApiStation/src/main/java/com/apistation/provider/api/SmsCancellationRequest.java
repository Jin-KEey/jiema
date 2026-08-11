package com.apistation.provider.api;

/** 取消或释放号码申请所需的本地关联信息。 */
public record SmsCancellationRequest(
        String requestId,
        String orderNo,
        String externalAllocationId,
        SmsProductMode productType
) {

    public SmsCancellationRequest {
        requestId = SmsProviderContractRules.identifier(requestId, "requestId", 128);
        orderNo = SmsProviderContractRules.identifier(orderNo, "orderNo", 64);
        externalAllocationId = SmsProviderContractRules.identifier(
                externalAllocationId, "externalAllocationId", 128);
        productType = SmsProviderContractRules.required(productType, "productType");
    }

    public SmsCancellationRequest(
            String requestId, String orderNo, String externalAllocationId) {
        this(requestId, orderNo, externalAllocationId, SmsProductMode.VERIFICATION_CODE);
    }
}
