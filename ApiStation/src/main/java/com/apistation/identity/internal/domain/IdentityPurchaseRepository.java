package com.apistation.identity.internal.domain;

import java.time.LocalDateTime;
import java.util.Optional;

public interface IdentityPurchaseRepository {
    Optional<IdentityPurchase> findByUserIdAndIdempotencyKey(Long userId, String key);
    IdentityPurchase save(IdentityPurchase purchase);
    IdentityPurchaseSearchResult searchVisibleByUserId(
            Long userId,
            LocalDateTime purchasedAfter,
            int page,
            int size);
}
