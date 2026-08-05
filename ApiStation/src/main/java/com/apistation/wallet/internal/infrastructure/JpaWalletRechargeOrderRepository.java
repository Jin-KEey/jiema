package com.apistation.wallet.internal.infrastructure;

import com.apistation.wallet.internal.domain.WalletRechargeOrder;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.util.Optional;

interface JpaWalletRechargeOrderRepository
        extends JpaRepository<WalletRechargeOrder, Long>,
        JpaSpecificationExecutor<WalletRechargeOrder> {

    Optional<WalletRechargeOrder> findByRechargeNo(String rechargeNo);

    Optional<WalletRechargeOrder> findByUserIdAndIdempotencyKey(
            Long userId,
            String idempotencyKey);
}
