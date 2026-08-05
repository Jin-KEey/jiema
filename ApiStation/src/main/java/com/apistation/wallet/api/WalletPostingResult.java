package com.apistation.wallet.api;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public record WalletPostingResult(
        Long id,
        String transactionNo,
        Long accountId,
        Long userId,
        WalletTransactionType type,
        String bizNo,
        WalletTransactionDirection direction,
        BigDecimal amount,
        String currency,
        BigDecimal availableBefore,
        BigDecimal availableAfter,
        BigDecimal frozenBefore,
        BigDecimal frozenAfter,
        String idempotencyKey,
        String referenceTransactionNo,
        String remark,
        LocalDateTime createdAt,
        boolean replayed) {
}
