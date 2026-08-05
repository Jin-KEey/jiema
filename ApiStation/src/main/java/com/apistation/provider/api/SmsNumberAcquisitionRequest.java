package com.apistation.provider.api;

import java.time.Instant;
import java.math.BigDecimal;

/** 号码申请命令；上游商品编码、成本和币种均为供应商尝试创建时锁定的受控映射快照。 */
public record SmsNumberAcquisitionRequest(
        String requestId,
        String orderNo,
        long productSkuId,
        String externalProductCode,
        BigDecimal quotedCost,
        String currency,
        String countryCode,
        String serviceCode,
        String operatorCode,
        String idempotencyKey,
        Instant deadlineAt
) {

    public SmsNumberAcquisitionRequest {
        requestId = SmsProviderContractRules.identifier(requestId, "requestId", 128);
        orderNo = SmsProviderContractRules.identifier(orderNo, "orderNo", 64);
        productSkuId = SmsProviderContractRules.positive(productSkuId, "productSkuId");
        externalProductCode = SmsProviderContractRules.identifier(
                externalProductCode, "externalProductCode", 128);
        quotedCost = SmsProviderContractRules.money(quotedCost, "quotedCost");
        currency = SmsProviderContractRules.currency(currency);
        countryCode = SmsProviderContractRules.code(countryCode, "countryCode", 16);
        serviceCode = SmsProviderContractRules.code(serviceCode, "serviceCode", 64);
        operatorCode = SmsProviderContractRules.optionalCode(operatorCode, "operatorCode", 64);
        idempotencyKey = SmsProviderContractRules.identifier(idempotencyKey, "idempotencyKey", 128);
        deadlineAt = SmsProviderContractRules.required(deadlineAt, "deadlineAt");
    }

    @Override
    public String toString() {
        return "SmsNumberAcquisitionRequest[requestId=" + requestId
                + ", orderNo=" + orderNo
                + ", productSkuId=" + productSkuId
                + ", externalProductCode=" + externalProductCode
                + ", quotedCost=" + quotedCost
                + ", currency=" + currency
                + ", countryCode=" + countryCode
                + ", serviceCode=" + serviceCode
                + ", operatorCode=" + operatorCode
                + ", idempotencyKey=***, deadlineAt=" + deadlineAt + "]";
    }
}
