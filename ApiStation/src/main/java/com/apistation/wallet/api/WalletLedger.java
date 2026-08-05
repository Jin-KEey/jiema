package com.apistation.wallet.api;

public interface WalletLedger {

    WalletPostingResult post(WalletPostingCommand command);
}
