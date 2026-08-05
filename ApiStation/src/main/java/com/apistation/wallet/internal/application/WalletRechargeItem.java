package com.apistation.wallet.internal.application;

import com.apistation.wallet.api.WalletRechargeChannel;
import com.apistation.wallet.api.WalletRechargeStatus;
import com.apistation.wallet.internal.domain.WalletRechargeOrder;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public record WalletRechargeItem(
        Long id,
        String rechargeNo,
        Long userId,
        Long accountId,
        BigDecimal amount,
        String currency,
        WalletRechargeChannel channel,
        String externalTradeNo,
        String idempotencyKey,
        WalletRechargeStatus status,
        LocalDateTime paidAt,
        LocalDateTime expiresAt,
        String remark,
        long version,
        LocalDateTime createdAt,
        LocalDateTime updatedAt) {

    static WalletRechargeItem from(WalletRechargeOrder order) {
        return new WalletRechargeItem(
                order.id(),
                order.rechargeNo(),
                order.userId(),
                order.accountId(),
                order.amount(),
                order.currency(),
                order.channel(),
                order.externalTradeNo(),
                order.idempotencyKey(),
                order.status(),
                order.paidAt(),
                order.expiresAt(),
                order.remark(),
                order.version(),
                order.createdAt(),
                order.updatedAt());
    }
}
