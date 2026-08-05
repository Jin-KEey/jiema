package com.apistation.product.internal.application;

import com.apistation.product.api.SkuStatus;

public record ChangeSkuStatusCommand(
        Long skuId,
        SkuStatus targetStatus,
        long version,
        String reason,
        Long operatorId,
        String clientIp,
        String traceId) {
}
