package com.apistation.wallet.internal.application;

import com.apistation.common.api.error.BusinessException;
import com.apistation.wallet.api.WalletErrorCode;
import com.apistation.wallet.internal.domain.WalletAccountRepository;
import com.apistation.wallet.internal.domain.WalletAccountSearchCriteria;
import com.apistation.wallet.internal.domain.WalletAccountSearchResult;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Locale;

@Service
public class WalletAccountQueryService {

    private final WalletAccountRepository walletAccountRepository;

    public WalletAccountQueryService(WalletAccountRepository walletAccountRepository) {
        this.walletAccountRepository = walletAccountRepository;
    }

    @Transactional(readOnly = true)
    public List<WalletAccountItem> findMine(Long userId) {
        return walletAccountRepository.findByUserId(userId).stream()
                .map(WalletAccountItem::from)
                .toList();
    }

    @Transactional(readOnly = true)
    public WalletAccountItem getMine(Long userId, String currency) {
        return walletAccountRepository.findByUserIdAndCurrency(userId, normalizeCurrency(currency))
                .map(WalletAccountItem::from)
                .orElseThrow(() -> new BusinessException(WalletErrorCode.ACCOUNT_NOT_FOUND));
    }

    @Transactional(readOnly = true)
    public WalletAccountItem get(Long accountId) {
        return walletAccountRepository.findById(accountId)
                .map(WalletAccountItem::from)
                .orElseThrow(() -> new BusinessException(WalletErrorCode.ACCOUNT_NOT_FOUND));
    }

    @Transactional(readOnly = true)
    public WalletAccountPage search(WalletAccountQuery query) {
        if (query.page() < 0 || query.size() < 1 || query.size() > 100
                || query.userId() != null && query.userId() <= 0) {
            throw new BusinessException(WalletErrorCode.INVALID_ACCOUNT_QUERY);
        }
        WalletAccountSearchResult result = walletAccountRepository.search(
                new WalletAccountSearchCriteria(
                        query.userId(), normalizeOptionalCurrency(query.currency()), query.status()),
                query.page(),
                query.size());
        return new WalletAccountPage(
                result.items().stream().map(WalletAccountItem::from).toList(),
                query.page(),
                query.size(),
                result.totalElements(),
                result.totalPages());
    }

    private static String normalizeCurrency(String value) {
        return value.strip().toUpperCase(Locale.ROOT);
    }

    private static String normalizeOptionalCurrency(String value) {
        return value == null || value.isBlank() ? null : normalizeCurrency(value);
    }
}
