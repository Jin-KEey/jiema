package com.apistation.wallet.internal.infrastructure;

import com.apistation.wallet.api.WalletTransactionType;
import com.apistation.wallet.internal.domain.WalletTransaction;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.Set;

interface JpaWalletTransactionRepository
        extends JpaRepository<WalletTransaction, Long>, JpaSpecificationExecutor<WalletTransaction> {

    Optional<WalletTransaction> findByTransactionNo(String transactionNo);

    Optional<WalletTransaction> findByUserIdAndIdempotencyKey(Long userId, String idempotencyKey);

    @Query("""
            select coalesce(sum(transaction.amount), 0)
            from WalletTransaction transaction
            where transaction.referenceTransactionNo = :referenceTransactionNo
              and transaction.type in :types
            """)
    BigDecimal sumAmountByReferenceAndTypes(
            @Param("referenceTransactionNo") String referenceTransactionNo,
            @Param("types") Set<WalletTransactionType> types);
}
