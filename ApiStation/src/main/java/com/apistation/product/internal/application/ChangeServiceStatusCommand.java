package com.apistation.product.internal.application;

import com.apistation.product.api.ServiceStatus;

public record ChangeServiceStatusCommand(
        Long serviceId,
        ServiceStatus targetStatus,
        long version,
        String reason,
        Long operatorId,
        String clientIp,
        String traceId) {
}
