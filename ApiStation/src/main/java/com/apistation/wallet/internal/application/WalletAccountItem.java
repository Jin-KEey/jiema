package com.apistation.wallet.internal.application;

import com.apistation.wallet.api.WalletStatus;
import com.apistation.wallet.internal.domain.WalletAccount;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public record WalletAccountItem(
        Long id,
        Long userId,
        String currency,
        BigDecimal availableBalance,
        BigDecimal frozenBalance,
        WalletStatus status,
        long version,
        LocalDateTime createdAt,
        LocalDateTime updatedAt) {

    static WalletAccountItem from(WalletAccount account) {
        return new WalletAccountItem(
                account.id(),
                account.userId(),
                account.currency(),
                account.availableBalance(),
                account.frozenBalance(),
                account.status(),
                account.version(),
                account.createdAt(),
                account.updatedAt());
    }
}
