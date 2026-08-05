package com.apistation.wallet.internal.application;

import com.apistation.wallet.api.WalletBalanceReader;
import com.apistation.wallet.api.WalletBalanceSnapshot;
import com.apistation.wallet.internal.domain.WalletAccount;
import com.apistation.wallet.internal.domain.WalletAccountRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Locale;
import java.util.Optional;

@Service
public class WalletBalanceReaderService implements WalletBalanceReader {

    private final WalletAccountRepository walletAccountRepository;

    public WalletBalanceReaderService(WalletAccountRepository walletAccountRepository) {
        this.walletAccountRepository = walletAccountRepository;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<WalletBalanceSnapshot> findByUserIdAndCurrency(
            Long userId,
            String currency) {
        if (userId == null || userId <= 0 || currency == null || currency.isBlank()) {
            return Optional.empty();
        }
        String normalizedCurrency = currency.strip().toUpperCase(Locale.ROOT);
        if (!normalizedCurrency.matches("[A-Z]{3}")) {
            return Optional.empty();
        }
        return walletAccountRepository.findByUserIdAndCurrency(userId, normalizedCurrency)
                .map(WalletBalanceReaderService::toSnapshot);
    }

    private static WalletBalanceSnapshot toSnapshot(WalletAccount account) {
        return new WalletBalanceSnapshot(
                account.id(),
                account.userId(),
                account.currency(),
                account.availableBalance(),
                account.frozenBalance(),
                account.status(),
                account.version());
    }
}
