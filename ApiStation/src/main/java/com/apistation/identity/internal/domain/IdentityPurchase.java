package com.apistation.identity.internal.domain;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public record IdentityPurchase(
        Long id,
        Long inventoryId,
        Long userId,
        BigDecimal price,
        String currency,
        String idempotencyKey,
        String freezeTransactionNo,
        String debitTransactionNo,
        LocalDateTime purchasedAt) {
}
