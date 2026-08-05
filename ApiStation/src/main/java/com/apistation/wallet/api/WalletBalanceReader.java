package com.apistation.wallet.api;

import java.util.Optional;

public interface WalletBalanceReader {

    Optional<WalletBalanceSnapshot> findByUserIdAndCurrency(Long userId, String currency);
}
