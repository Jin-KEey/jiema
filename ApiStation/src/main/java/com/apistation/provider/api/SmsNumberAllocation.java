package com.apistation.provider.api;

import java.math.BigDecimal;
import java.time.Instant;

/** 供应商号码申请结果；号码属于敏感业务数据，不应写入日志。 */
public record SmsNumberAllocation(
        String providerCode,
        String externalAllocationId,
        String phoneNumber,
        String countryCode,
        BigDecimal cost,
        String currency,
        Instant allocatedAt,
        Instant expiresAt
) {

    public SmsNumberAllocation {
        providerCode = SmsProviderContractRules.providerCode(providerCode);
        externalAllocationId = SmsProviderContractRules.identifier(
                externalAllocationId, "externalAllocationId", 128);
        phoneNumber = SmsProviderContractRules.phoneNumber(phoneNumber);
        countryCode = SmsProviderContractRules.code(countryCode, "countryCode", 16);
        cost = SmsProviderContractRules.money(cost, "cost");
        currency = SmsProviderContractRules.currency(currency);
        allocatedAt = SmsProviderContractRules.required(allocatedAt, "allocatedAt");
        expiresAt = SmsProviderContractRules.after(expiresAt, allocatedAt, "expiresAt", "allocatedAt");
    }

    @Override
    public String toString() {
        return "SmsNumberAllocation[providerCode=" + providerCode
                + ", externalAllocationId=" + externalAllocationId
                + ", phoneNumber=***, countryCode=" + countryCode
                + ", cost=" + cost
                + ", currency=" + currency
                + ", allocatedAt=" + allocatedAt
                + ", expiresAt=" + expiresAt + "]";
    }
}
