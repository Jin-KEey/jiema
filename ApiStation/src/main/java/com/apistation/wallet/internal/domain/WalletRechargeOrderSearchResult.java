package com.apistation.wallet.internal.domain;

import java.util.List;

public record WalletRechargeOrderSearchResult(
        List<WalletRechargeOrder> items,
        long totalElements,
        int totalPages) {

    public WalletRechargeOrderSearchResult {
        items = List.copyOf(items);
    }
}
