package com.apistation.provider.internal.application;

public record ChangeProviderMappingStatusCommand(
        Long productSkuId,
        Long mappingId,
        String status,
        long version,
        String reason,
        Long operatorId,
        String clientIp,
        String traceId) {
}
