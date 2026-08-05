package com.apistation.wallet.internal.infrastructure;

import com.apistation.wallet.internal.domain.WalletAccount;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.util.List;
import java.util.Optional;

interface JpaWalletAccountRepository
        extends JpaRepository<WalletAccount, Long>, JpaSpecificationExecutor<WalletAccount> {

    Optional<WalletAccount> findByUserIdAndCurrency(Long userId, String currency);

    List<WalletAccount> findAllByUserIdOrderByCurrencyAscIdAsc(Long userId);
}
