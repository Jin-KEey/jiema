package com.apistation.wallet.internal.domain;

import com.apistation.wallet.api.WalletStatus;

public record WalletAccountSearchCriteria(
        Long userId,
        String currency,
        WalletStatus status) {
}
