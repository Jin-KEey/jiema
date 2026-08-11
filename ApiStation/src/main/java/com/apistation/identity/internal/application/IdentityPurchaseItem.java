package com.apistation.identity.internal.application;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public record IdentityPurchaseItem(
        Long id,
        Long inventoryId,
        String name,
        String identityNumber,
        BigDecimal price,
        String currency,
        LocalDateTime purchasedAt,
        LocalDateTime expiresAt) { }
