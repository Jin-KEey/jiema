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
        Instant deadlineAt,
        SmsProductMode productType,
        String receptionKeyword,
        String externalProductUid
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
        productType = SmsProviderContractRules.required(productType, "productType");
        receptionKeyword = normalizeKeyword(productType, receptionKeyword);
        externalProductUid = normalizeOptionalIdentifier(externalProductUid, "externalProductUid", 128);
    }

    public SmsNumberAcquisitionRequest(
            String requestId, String orderNo, long productSkuId,
            String externalProductCode, BigDecimal quotedCost, String currency,
            String countryCode, String serviceCode, String operatorCode,
            String idempotencyKey, Instant deadlineAt) {
        this(requestId, orderNo, productSkuId, externalProductCode, quotedCost,
                currency, countryCode, serviceCode, operatorCode, idempotencyKey,
                deadlineAt, SmsProductMode.VERIFICATION_CODE, null, null);
    }

    public SmsNumberAcquisitionRequest(
            String requestId, String orderNo, long productSkuId,
            String externalProductCode, BigDecimal quotedCost, String currency,
            String countryCode, String serviceCode, String operatorCode,
            String idempotencyKey, Instant deadlineAt,
            SmsProductMode productType, String receptionKeyword) {
        this(requestId, orderNo, productSkuId, externalProductCode, quotedCost, currency,
                countryCode, serviceCode, operatorCode, idempotencyKey, deadlineAt,
                productType, receptionKeyword, null);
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
                + ", productType=" + productType
                + ", receptionKeyword=" + (receptionKeyword == null ? "null" : "***")
                + ", externalProductUid=" + externalProductUid
                + ", idempotencyKey=***, deadlineAt=" + deadlineAt + "]";
    }

    private static String normalizeKeyword(SmsProductMode type, String value) {
        if (type == SmsProductMode.VERIFICATION_CODE) {
            if (value != null && !value.isBlank()) {
                throw new IllegalArgumentException("receptionKeyword is unsupported");
            }
            return null;
        }
        return SmsProviderContractRules.identifier(value, "receptionKeyword", 128);
    }

    private static String normalizeOptionalIdentifier(String value, String field, int maxLength) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return SmsProviderContractRules.identifier(value, field, maxLength);
    }
}
