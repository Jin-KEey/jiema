package com.apistation.wallet.internal.application;

public record OpenWalletAccountCommand(
        Long userId,
        String currency,
        String clientIp,
        String traceId) {
}
