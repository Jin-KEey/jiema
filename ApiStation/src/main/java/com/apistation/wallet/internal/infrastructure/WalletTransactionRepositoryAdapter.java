package com.apistation.wallet.internal.infrastructure;

import com.apistation.wallet.api.WalletTransactionType;
import com.apistation.wallet.internal.domain.WalletTransaction;
import com.apistation.wallet.internal.domain.WalletTransactionRepository;
import com.apistation.wallet.internal.domain.WalletTransactionSearchCriteria;
import com.apistation.wallet.internal.domain.WalletTransactionSearchResult;
import jakarta.persistence.EntityManager;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.Set;

@Repository
class WalletTransactionRepositoryAdapter implements WalletTransactionRepository {

    private final JpaWalletTransactionRepository jpaRepository;
    private final EntityManager entityManager;

    WalletTransactionRepositoryAdapter(
            JpaWalletTransactionRepository jpaRepository,
            EntityManager entityManager) {
        this.jpaRepository = jpaRepository;
        this.entityManager = entityManager;
    }

    @Override
    public Optional<WalletTransaction> findByTransactionNo(String transactionNo) {
        return jpaRepository.findByTransactionNo(transactionNo);
    }

    @Override
    public Optional<WalletTransaction> findByUserIdAndIdempotencyKey(
            Long userId,
            String idempotencyKey) {
        return jpaRepository.findByUserIdAndIdempotencyKey(userId, idempotencyKey);
    }

    @Override
    public BigDecimal sumAmountByReferenceAndTypes(
            String referenceTransactionNo,
            Set<WalletTransactionType> types) {
        return jpaRepository.sumAmountByReferenceAndTypes(referenceTransactionNo, types);
    }

    @Override
    public WalletTransaction append(WalletTransaction transaction) {
        if (transaction.id() != null) {
            throw new IllegalArgumentException("wallet transactions are append-only");
        }
        entityManager.persist(transaction);
        entityManager.flush();
        return transaction;
    }

    @Override
    public WalletTransactionSearchResult search(
            WalletTransactionSearchCriteria criteria,
            int page,
            int size) {
        Specification<WalletTransaction> specification = Specification.unrestricted();
        if (criteria.userId() != null) {
            specification = specification.and((root, query, builder) ->
                    builder.equal(root.get("userId"), criteria.userId()));
        }
        if (criteria.accountId() != null) {
            specification = specification.and((root, query, builder) ->
                    builder.equal(root.get("accountId"), criteria.accountId()));
        }
        if (criteria.currency() != null) {
            specification = specification.and((root, query, builder) ->
                    builder.equal(root.get("currency"), criteria.currency()));
        }
        if (criteria.type() != null) {
            specification = specification.and((root, query, builder) ->
                    builder.equal(root.get("type"), criteria.type()));
        }
        if (criteria.direction() != null) {
            specification = specification.and((root, query, builder) ->
                    builder.equal(root.get("direction"), criteria.direction()));
        }
        if (criteria.bizNo() != null) {
            specification = specification.and((root, query, builder) ->
                    builder.equal(root.get("bizNo"), criteria.bizNo()));
        }
        Sort sort = Sort.by(Sort.Direction.DESC, "createdAt")
                .and(Sort.by(Sort.Direction.DESC, "id"));
        Page<WalletTransaction> result = jpaRepository.findAll(
                specification, PageRequest.of(page, size, sort));
        return new WalletTransactionSearchResult(
                result.getContent(), result.getTotalElements(), result.getTotalPages());
    }
}
