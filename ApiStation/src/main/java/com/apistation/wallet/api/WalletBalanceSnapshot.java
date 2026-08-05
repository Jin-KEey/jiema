package com.apistation.wallet.api;

import java.math.BigDecimal;

public record WalletBalanceSnapshot(
        Long accountId,
        Long userId,
        String currency,
        BigDecimal availableBalance,
        BigDecimal frozenBalance,
        WalletStatus status,
        long version) {
}
