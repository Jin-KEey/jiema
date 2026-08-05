package com.apistation.provider.internal.application;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public record ProviderReconciliationItem(
        String correlationHash,
        String source,
        String status,
        BigDecimal cost,
        String currency,
        boolean hasSmsCode,
        LocalDateTime observedAt) {
}
