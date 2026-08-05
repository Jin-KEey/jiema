package com.apistation.wallet.api;

public interface CustomerWalletBalanceReader {

    CustomerWalletBalanceView getOwned(Long userId, String currency);
}
