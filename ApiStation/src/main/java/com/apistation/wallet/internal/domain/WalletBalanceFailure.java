package com.apistation.wallet.internal.domain;

public enum WalletBalanceFailure {
    ACCOUNT_UNAVAILABLE,
    INSUFFICIENT_AVAILABLE,
    INSUFFICIENT_FROZEN,
    BALANCE_LIMIT_EXCEEDED
}
