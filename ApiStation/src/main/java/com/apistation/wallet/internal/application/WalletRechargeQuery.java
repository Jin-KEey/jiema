package com.apistation.wallet.internal.application;

import com.apistation.wallet.api.WalletRechargeChannel;
import com.apistation.wallet.api.WalletRechargeStatus;

public record WalletRechargeQuery(
        Long userId,
        Long accountId,
        String currency,
        WalletRechargeChannel channel,
        WalletRechargeStatus status,
        int page,
        int size) {
}
