package com.apistation.wallet.api;

import java.util.Optional;

public interface WalletTransactionReferenceReader {

    Optional<WalletTransactionReference> findByUserIdAndIdempotencyKey(
            Long userId,
            String idempotencyKey);
}
