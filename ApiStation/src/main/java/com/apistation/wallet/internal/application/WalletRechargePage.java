package com.apistation.wallet.internal.application;

import java.util.List;

public record WalletRechargePage(
        List<WalletRechargeItem> items,
        int page,
        int size,
        long totalElements,
        int totalPages) {

    public WalletRechargePage {
        items = List.copyOf(items);
    }
}
