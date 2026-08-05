package com.apistation.wallet.internal.application;

import com.apistation.wallet.api.WalletTransactionDirection;
import com.apistation.wallet.api.WalletTransactionType;
import com.apistation.wallet.internal.domain.WalletTransaction;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public record WalletTransactionItem(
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
        LocalDateTime createdAt) {

    static WalletTransactionItem from(WalletTransaction transaction) {
        return new WalletTransactionItem(
                transaction.id(),
                transaction.transactionNo(),
                transaction.accountId(),
                transaction.userId(),
                transaction.type(),
                transaction.bizNo(),
                transaction.direction(),
                transaction.amount(),
                transaction.currency(),
                transaction.availableBefore(),
                transaction.availableAfter(),
                transaction.frozenBefore(),
                transaction.frozenAfter(),
                transaction.idempotencyKey(),
                transaction.referenceTransactionNo(),
                transaction.remark(),
                transaction.createdAt());
    }
}
