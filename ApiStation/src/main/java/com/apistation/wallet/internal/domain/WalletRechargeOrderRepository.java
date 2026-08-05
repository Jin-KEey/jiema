package com.apistation.wallet.internal.domain;

import java.util.Optional;

public interface WalletRechargeOrderRepository {

    Optional<WalletRechargeOrder> findByRechargeNo(String rechargeNo);

    Optional<WalletRechargeOrder> findByUserIdAndIdempotencyKey(
            Long userId,
            String idempotencyKey);

    WalletRechargeOrder save(WalletRechargeOrder order);

    WalletRechargeOrderSearchResult search(
            WalletRechargeOrderSearchCriteria criteria,
            int page,
            int size);
}
