package com.apistation.wallet.internal.domain;

import com.apistation.wallet.api.WalletRechargeChannel;
import com.apistation.wallet.api.WalletRechargeStatus;

public record WalletRechargeOrderSearchCriteria(
        Long userId,
        Long accountId,
        String currency,
        WalletRechargeChannel channel,
        WalletRechargeStatus status) {
}
