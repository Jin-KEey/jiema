package com.apistation.provider.internal.application;

import java.math.BigDecimal;

public record UpdateProviderMappingCommand(
        Long productSkuId,
        Long mappingId,
        String externalProductCode,
        String externalProductUid,
        BigDecimal providerCost,
        String currency,
        int routePriority,
        String status,
        long version,
        String reason,
        Long operatorId,
        String clientIp,
        String traceId) {

    public UpdateProviderMappingCommand(
            Long productSkuId,
            Long mappingId,
            String externalProductCode,
            BigDecimal providerCost,
            String currency,
            int routePriority,
            String status,
            long version,
            String reason,
            Long operatorId,
            String clientIp,
            String traceId) {
        this(productSkuId, mappingId, externalProductCode, null, providerCost, currency,
                routePriority, status, version, reason, operatorId, clientIp, traceId);
    }
}
