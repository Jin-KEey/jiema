package com.apistation.wallet.internal.application;

import java.math.BigDecimal;

public record AdminWalletBalanceAdjustmentCommand(
        Long accountId,
        String operation,
        BigDecimal amount,
        String idempotencyKey,
        String reason,
        Long operatorId,
        String clientIp,
        String traceId) {
}
