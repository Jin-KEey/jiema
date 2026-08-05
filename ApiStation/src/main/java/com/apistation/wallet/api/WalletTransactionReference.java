package com.apistation.wallet.api;

import java.math.BigDecimal;

public record WalletTransactionReference(
        String transactionNo,
        Long userId,
        Long accountId,
        WalletTransactionType type,
        String bizNo,
        BigDecimal amount,
        String currency,
        String idempotencyKey,
        String referenceTransactionNo) {
}
