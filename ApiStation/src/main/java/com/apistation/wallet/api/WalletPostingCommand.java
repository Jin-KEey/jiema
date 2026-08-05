package com.apistation.wallet.api;

import java.math.BigDecimal;

public record WalletPostingCommand(
        Long userId,
        String currency,
        WalletTransactionType type,
        String bizNo,
        BigDecimal amount,
        String idempotencyKey,
        String referenceTransactionNo,
        String remark) {
}
