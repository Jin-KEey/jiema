package com.apistation.wallet.internal.application;

import java.math.BigDecimal;

public record CreateWalletRechargeCommand(
        Long userId,
        String currency,
        BigDecimal amount,
        String idempotencyKey) {
}
