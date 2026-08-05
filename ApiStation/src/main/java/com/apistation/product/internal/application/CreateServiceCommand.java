package com.apistation.product.internal.application;

import com.apistation.product.api.ServiceStatus;

public record CreateServiceCommand(
        String serviceCode,
        String serviceName,
        String platformName,
        String description,
        String iconUrl,
        int sortNo,
        ServiceStatus status,
        Long operatorId,
        String clientIp,
        String traceId) {
}
