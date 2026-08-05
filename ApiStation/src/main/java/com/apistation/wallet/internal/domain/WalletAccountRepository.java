package com.apistation.wallet.internal.domain;

import java.util.List;
import java.util.Optional;

public interface WalletAccountRepository {

    Optional<WalletAccount> findById(Long accountId);

    Optional<WalletAccount> findByUserIdAndCurrency(Long userId, String currency);

    List<WalletAccount> findByUserId(Long userId);

    WalletAccount save(WalletAccount account);

    WalletAccountSearchResult search(WalletAccountSearchCriteria criteria, int page, int size);
}
