package com.apistation.wallet.api;

import java.math.BigDecimal;

public record CustomerWalletBalanceView(
        String currency,
        BigDecimal availableBalance,
        BigDecimal frozenBalance,
        BigDecimal totalBalance) {
}
