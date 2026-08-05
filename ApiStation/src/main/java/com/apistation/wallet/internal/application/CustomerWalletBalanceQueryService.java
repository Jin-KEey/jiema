package com.apistation.wallet.internal.application;

import com.apistation.common.api.error.BusinessException;
import com.apistation.wallet.api.CustomerWalletBalanceReader;
import com.apistation.wallet.api.CustomerWalletBalanceView;
import com.apistation.wallet.api.WalletBalanceReader;
import com.apistation.wallet.api.WalletBalanceSnapshot;
import com.apistation.wallet.api.WalletErrorCode;
import org.springframework.stereotype.Service;

import java.util.Locale;

@Service
public class CustomerWalletBalanceQueryService implements CustomerWalletBalanceReader {

    private final WalletBalanceReader walletBalanceReader;

    public CustomerWalletBalanceQueryService(WalletBalanceReader walletBalanceReader) {
        this.walletBalanceReader = walletBalanceReader;
    }

    @Override
    public CustomerWalletBalanceView getOwned(Long userId, String currency) {
        if (userId == null || userId <= 0 || currency == null || currency.isBlank()) {
            throw new BusinessException(WalletErrorCode.INVALID_ACCOUNT_QUERY);
        }
        String normalizedCurrency = currency.strip().toUpperCase(Locale.ROOT);
        if (!normalizedCurrency.matches("[A-Z]{3}")) {
            throw new BusinessException(WalletErrorCode.INVALID_ACCOUNT_QUERY);
        }
        WalletBalanceSnapshot balance = walletBalanceReader
                .findByUserIdAndCurrency(userId, normalizedCurrency)
                .orElseThrow(() -> new BusinessException(WalletErrorCode.ACCOUNT_NOT_FOUND));
        return new CustomerWalletBalanceView(
                balance.currency(),
                balance.availableBalance(),
                balance.frozenBalance(),
                balance.availableBalance().add(balance.frozenBalance()));
    }
}
