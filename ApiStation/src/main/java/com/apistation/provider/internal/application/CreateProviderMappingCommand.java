package com.apistation.provider.internal.application;

import java.math.BigDecimal;

public record CreateProviderMappingCommand(
        Long productSkuId,
        String providerCode,
        String externalProductCode,
        String externalProductUid,
        BigDecimal providerCost,
        String currency,
        int routePriority,
        String status,
        String reason,
        Long operatorId,
        String clientIp,
        String traceId) {

    public CreateProviderMappingCommand(
            Long productSkuId,
            String providerCode,
            String externalProductCode,
            BigDecimal providerCost,
            String currency,
            int routePriority,
            String status,
            String reason,
            Long operatorId,
            String clientIp,
            String traceId) {
        this(productSkuId, providerCode, externalProductCode, null, providerCost, currency,
                routePriority, status, reason, operatorId, clientIp, traceId);
    }
}
