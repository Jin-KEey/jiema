package com.apistation.wallet.internal.application;

import com.apistation.wallet.api.WalletStatus;

public record ChangeWalletAccountStatusCommand(
        Long accountId,
        WalletStatus targetStatus,
        long version,
        String reason,
        Long operatorId,
        String clientIp,
        String traceId) {
}
