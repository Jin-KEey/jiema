package com.apistation.wallet.internal.application;

import com.apistation.wallet.api.WalletTransactionDirection;
import com.apistation.wallet.api.WalletTransactionType;

public record WalletTransactionQuery(
        Long userId,
        Long accountId,
        String currency,
        WalletTransactionType type,
        WalletTransactionDirection direction,
        String bizNo,
        int page,
        int size) {
}
