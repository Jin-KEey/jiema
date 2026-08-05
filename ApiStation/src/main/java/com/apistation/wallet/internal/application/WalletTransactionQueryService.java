package com.apistation.wallet.internal.application;

import com.apistation.common.api.error.BusinessException;
import com.apistation.wallet.api.WalletErrorCode;
import com.apistation.wallet.internal.domain.WalletTransaction;
import com.apistation.wallet.internal.domain.WalletTransactionRepository;
import com.apistation.wallet.internal.domain.WalletTransactionSearchCriteria;
import com.apistation.wallet.internal.domain.WalletTransactionSearchResult;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Locale;

@Service
public class WalletTransactionQueryService {

    private final WalletTransactionRepository walletTransactionRepository;

    public WalletTransactionQueryService(WalletTransactionRepository walletTransactionRepository) {
        this.walletTransactionRepository = walletTransactionRepository;
    }

    @Transactional(readOnly = true)
    public WalletTransactionItem getMine(Long userId, String transactionNo) {
        WalletTransaction transaction = find(transactionNo);
        if (!transaction.userId().equals(userId)) {
            throw new BusinessException(WalletErrorCode.TRANSACTION_NOT_FOUND);
        }
        return WalletTransactionItem.from(transaction);
    }

    @Transactional(readOnly = true)
    public WalletTransactionPage searchMine(Long userId, WalletTransactionQuery query) {
        if (userId == null || userId <= 0) {
            throw new BusinessException(WalletErrorCode.INVALID_TRANSACTION_QUERY);
        }
        return search(new WalletTransactionQuery(
                userId,
                query.accountId(),
                query.currency(),
                query.type(),
                query.direction(),
                query.bizNo(),
                query.page(),
                query.size()));
    }

    @Transactional(readOnly = true)
    public WalletTransactionItem get(String transactionNo) {
        return WalletTransactionItem.from(find(transactionNo));
    }

    @Transactional(readOnly = true)
    public WalletTransactionPage search(WalletTransactionQuery query) {
        validateQuery(query);
        WalletTransactionSearchResult result = walletTransactionRepository.search(
                new WalletTransactionSearchCriteria(
                        query.userId(),
                        query.accountId(),
                        normalizeOptionalCurrency(query.currency()),
                        query.type(),
                        query.direction(),
                        normalizeOptional(query.bizNo(), 64)),
                query.page(),
                query.size());
        return new WalletTransactionPage(
                result.items().stream().map(WalletTransactionItem::from).toList(),
                query.page(),
                query.size(),
                result.totalElements(),
                result.totalPages());
    }

    private WalletTransaction find(String transactionNo) {
        String normalized = normalizeOptional(transactionNo, 64);
        if (normalized == null) {
            throw new BusinessException(WalletErrorCode.TRANSACTION_NOT_FOUND);
        }
        return walletTransactionRepository.findByTransactionNo(normalized)
                .orElseThrow(() -> new BusinessException(WalletErrorCode.TRANSACTION_NOT_FOUND));
    }

    private static void validateQuery(WalletTransactionQuery query) {
        if (query == null || query.page() < 0 || query.size() < 1 || query.size() > 100
                || query.userId() != null && query.userId() <= 0
                || query.accountId() != null && query.accountId() <= 0) {
            throw new BusinessException(WalletErrorCode.INVALID_TRANSACTION_QUERY);
        }
        normalizeOptionalCurrency(query.currency());
        normalizeOptional(query.bizNo(), 64);
    }

    private static String normalizeOptionalCurrency(String value) {
        String normalized = normalizeOptional(value, 3);
        if (normalized == null) {
            return null;
        }
        normalized = normalized.toUpperCase(Locale.ROOT);
        if (!normalized.matches("[A-Z]{3}")) {
            throw new BusinessException(WalletErrorCode.INVALID_TRANSACTION_QUERY);
        }
        return normalized;
    }

    private static String normalizeOptional(String value, int maxLength) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String normalized = value.strip();
        if (normalized.length() > maxLength) {
            throw new BusinessException(WalletErrorCode.INVALID_TRANSACTION_QUERY);
        }
        return normalized;
    }
}
