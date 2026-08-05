package com.apistation.product.internal.application;

public record UpdateServiceCommand(
        Long serviceId,
        String serviceCode,
        String serviceName,
        String platformName,
        String description,
        String iconUrl,
        int sortNo,
        long version,
        String reason,
        Long operatorId,
        String clientIp,
        String traceId) {
}
