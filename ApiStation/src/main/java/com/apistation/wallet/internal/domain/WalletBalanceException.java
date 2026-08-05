package com.apistation.wallet.internal.domain;

public class WalletBalanceException extends RuntimeException {

    private final WalletBalanceFailure failure;

    public WalletBalanceException(WalletBalanceFailure failure) {
        super(failure.name());
        this.failure = failure;
    }

    public WalletBalanceFailure failure() {
        return failure;
    }
}
