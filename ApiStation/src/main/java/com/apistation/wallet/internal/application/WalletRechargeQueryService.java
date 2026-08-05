package com.apistation.wallet.internal.application;

import com.apistation.common.api.error.BusinessException;
import com.apistation.wallet.api.WalletErrorCode;
import com.apistation.wallet.internal.domain.WalletRechargeOrder;
import com.apistation.wallet.internal.domain.WalletRechargeOrderRepository;
import com.apistation.wallet.internal.domain.WalletRechargeOrderSearchCriteria;
import com.apistation.wallet.internal.domain.WalletRechargeOrderSearchResult;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Locale;

@Service
public class WalletRechargeQueryService {

    private final WalletRechargeOrderRepository rechargeOrderRepository;

    public WalletRechargeQueryService(WalletRechargeOrderRepository rechargeOrderRepository) {
        this.rechargeOrderRepository = rechargeOrderRepository;
    }

    @Transactional(readOnly = true)
    public WalletRechargeItem getMine(Long userId, String rechargeNo) {
        WalletRechargeOrder order = find(rechargeNo);
        if (!order.userId().equals(userId)) {
            throw new BusinessException(WalletErrorCode.RECHARGE_NOT_FOUND);
        }
        return WalletRechargeItem.from(order);
    }

    @Transactional(readOnly = true)
    public WalletRechargePage searchMine(Long userId, WalletRechargeQuery query) {
        if (userId == null || userId <= 0 || query == null) {
            throw new BusinessException(WalletErrorCode.INVALID_RECHARGE_QUERY);
        }
        return search(new WalletRechargeQuery(
                userId,
                query.accountId(),
                query.currency(),
                query.channel(),
                query.status(),
                query.page(),
                query.size()));
    }

    @Transactional(readOnly = true)
    public WalletRechargeItem get(String rechargeNo) {
        return WalletRechargeItem.from(find(rechargeNo));
    }

    @Transactional(readOnly = true)
    public WalletRechargePage search(WalletRechargeQuery query) {
        validateQuery(query);
        WalletRechargeOrderSearchResult result = rechargeOrderRepository.search(
                new WalletRechargeOrderSearchCriteria(
                        query.userId(),
                        query.accountId(),
                        normalizeOptionalCurrency(query.currency()),
                        query.channel(),
                        query.status()),
                query.page(),
                query.size());
        return new WalletRechargePage(
                result.items().stream().map(WalletRechargeItem::from).toList(),
                query.page(),
                query.size(),
                result.totalElements(),
                result.totalPages());
    }

    private WalletRechargeOrder find(String rechargeNo) {
        String normalized = normalizeOptional(rechargeNo, 64);
        if (normalized == null) {
            throw new BusinessException(WalletErrorCode.RECHARGE_NOT_FOUND);
        }
        return rechargeOrderRepository.findByRechargeNo(normalized)
                .orElseThrow(() -> new BusinessException(WalletErrorCode.RECHARGE_NOT_FOUND));
    }

    private static void validateQuery(WalletRechargeQuery query) {
        if (query == null || query.page() < 0 || query.size() < 1 || query.size() > 100
                || query.userId() != null && query.userId() <= 0
                || query.accountId() != null && query.accountId() <= 0) {
            throw new BusinessException(WalletErrorCode.INVALID_RECHARGE_QUERY);
        }
        normalizeOptionalCurrency(query.currency());
    }

    private static String normalizeOptionalCurrency(String value) {
        String normalized = normalizeOptional(value, 3);
        if (normalized == null) {
            return null;
        }
        normalized = normalized.toUpperCase(Locale.ROOT);
        if (!normalized.matches("[A-Z]{3}")) {
            throw new BusinessException(WalletErrorCode.INVALID_RECHARGE_QUERY);
        }
        return normalized;
    }

    private static String normalizeOptional(String value, int maxLength) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String normalized = value.strip();
        if (normalized.length() > maxLength) {
            throw new BusinessException(WalletErrorCode.INVALID_RECHARGE_QUERY);
        }
        return normalized;
    }
}
