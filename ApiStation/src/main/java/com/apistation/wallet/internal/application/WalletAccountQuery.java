package com.apistation.wallet.internal.application;

import com.apistation.wallet.api.WalletStatus;

public record WalletAccountQuery(
        Long userId,
        String currency,
        WalletStatus status,
        int page,
        int size) {
}
