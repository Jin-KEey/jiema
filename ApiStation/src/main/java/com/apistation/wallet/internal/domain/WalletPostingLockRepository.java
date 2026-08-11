package com.apistation.wallet.internal.domain;

public interface WalletPostingLockRepository {

    boolean lockUser(Long userId);

    boolean lockUserForAccount(Long accountId);
}
