package com.apistation.wallet.internal.domain;

import com.apistation.wallet.api.WalletTransactionDirection;
import com.apistation.wallet.api.WalletTransactionType;

public record WalletTransactionSearchCriteria(
        Long userId,
        Long accountId,
        String currency,
        WalletTransactionType type,
        WalletTransactionDirection direction,
        String bizNo) {
}
