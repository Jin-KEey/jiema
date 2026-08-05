package com.apistation.wallet.internal.infrastructure;

import com.apistation.wallet.internal.domain.WalletAccount;
import com.apistation.wallet.internal.domain.WalletAccountRepository;
import com.apistation.wallet.internal.domain.WalletAccountSearchCriteria;
import com.apistation.wallet.internal.domain.WalletAccountSearchResult;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
class WalletAccountRepositoryAdapter implements WalletAccountRepository {

    private final JpaWalletAccountRepository jpaRepository;

    WalletAccountRepositoryAdapter(JpaWalletAccountRepository jpaRepository) {
        this.jpaRepository = jpaRepository;
    }

    @Override
    public Optional<WalletAccount> findById(Long accountId) {
        return jpaRepository.findById(accountId);
    }

    @Override
    public Optional<WalletAccount> findByUserIdAndCurrency(Long userId, String currency) {
        return jpaRepository.findByUserIdAndCurrency(userId, currency);
    }

    @Override
    public List<WalletAccount> findByUserId(Long userId) {
        return jpaRepository.findAllByUserIdOrderByCurrencyAscIdAsc(userId);
    }

    @Override
    public WalletAccount save(WalletAccount account) {
        return jpaRepository.saveAndFlush(account);
    }

    @Override
    public WalletAccountSearchResult search(
            WalletAccountSearchCriteria criteria,
            int page,
            int size) {
        Specification<WalletAccount> specification = Specification.unrestricted();
        if (criteria.userId() != null) {
            specification = specification.and((root, query, builder) ->
                    builder.equal(root.get("userId"), criteria.userId()));
        }
        if (criteria.currency() != null) {
            specification = specification.and((root, query, builder) ->
                    builder.equal(root.get("currency"), criteria.currency()));
        }
        if (criteria.status() != null) {
            specification = specification.and((root, query, builder) ->
                    builder.equal(root.get("status"), criteria.status()));
        }
        Sort sort = Sort.by(Sort.Direction.DESC, "createdAt")
                .and(Sort.by(Sort.Direction.DESC, "id"));
        Page<WalletAccount> result = jpaRepository.findAll(
                specification, PageRequest.of(page, size, sort));
        return new WalletAccountSearchResult(
                result.getContent(), result.getTotalElements(), result.getTotalPages());
    }
}
