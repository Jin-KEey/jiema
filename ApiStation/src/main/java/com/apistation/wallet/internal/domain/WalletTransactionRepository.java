package com.apistation.wallet.internal.domain;

import com.apistation.wallet.api.WalletTransactionType;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.Set;

public interface WalletTransactionRepository {

    Optional<WalletTransaction> findByTransactionNo(String transactionNo);

    Optional<WalletTransaction> findByUserIdAndIdempotencyKey(Long userId, String idempotencyKey);

    BigDecimal sumAmountByReferenceAndTypes(
            String referenceTransactionNo,
            Set<WalletTransactionType> types);

    WalletTransaction append(WalletTransaction transaction);

    WalletTransactionSearchResult search(
            WalletTransactionSearchCriteria criteria,
            int page,
            int size);
}
