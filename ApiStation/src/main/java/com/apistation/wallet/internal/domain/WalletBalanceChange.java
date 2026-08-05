package com.apistation.wallet.internal.domain;

import java.math.BigDecimal;

public record WalletBalanceChange(
        BigDecimal availableBefore,
        BigDecimal availableAfter,
        BigDecimal frozenBefore,
        BigDecimal frozenAfter) {
}
