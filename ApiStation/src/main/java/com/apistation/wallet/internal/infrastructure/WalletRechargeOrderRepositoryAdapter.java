package com.apistation.wallet.internal.infrastructure;

import com.apistation.wallet.internal.domain.WalletRechargeOrder;
import com.apistation.wallet.internal.domain.WalletRechargeOrderRepository;
import com.apistation.wallet.internal.domain.WalletRechargeOrderSearchCriteria;
import com.apistation.wallet.internal.domain.WalletRechargeOrderSearchResult;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
class WalletRechargeOrderRepositoryAdapter implements WalletRechargeOrderRepository {

    private final JpaWalletRechargeOrderRepository jpaRepository;

    WalletRechargeOrderRepositoryAdapter(JpaWalletRechargeOrderRepository jpaRepository) {
        this.jpaRepository = jpaRepository;
    }

    @Override
    public Optional<WalletRechargeOrder> findByRechargeNo(String rechargeNo) {
        return jpaRepository.findByRechargeNo(rechargeNo);
    }

    @Override
    public Optional<WalletRechargeOrder> findByUserIdAndIdempotencyKey(
            Long userId,
            String idempotencyKey) {
        return jpaRepository.findByUserIdAndIdempotencyKey(userId, idempotencyKey);
    }

    @Override
    public WalletRechargeOrder save(WalletRechargeOrder order) {
        return jpaRepository.saveAndFlush(order);
    }

    @Override
    public WalletRechargeOrderSearchResult search(
            WalletRechargeOrderSearchCriteria criteria,
            int page,
            int size) {
        Specification<WalletRechargeOrder> specification = Specification.unrestricted();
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
        if (criteria.channel() != null) {
            specification = specification.and((root, query, builder) ->
                    builder.equal(root.get("channel"), criteria.channel()));
        }
        if (criteria.status() != null) {
            specification = specification.and((root, query, builder) ->
                    builder.equal(root.get("status"), criteria.status()));
        }
        Sort sort = Sort.by(Sort.Direction.DESC, "createdAt")
                .and(Sort.by(Sort.Direction.DESC, "id"));
        Page<WalletRechargeOrder> result = jpaRepository.findAll(
                specification, PageRequest.of(page, size, sort));
        return new WalletRechargeOrderSearchResult(
                result.getContent(), result.getTotalElements(), result.getTotalPages());
    }
}
