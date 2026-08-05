package com.apistation.wallet.internal.application;

import java.util.List;

public record WalletTransactionPage(
        List<WalletTransactionItem> items,
        int page,
        int size,
        long totalElements,
        int totalPages) {

    public WalletTransactionPage {
        items = List.copyOf(items);
    }
}
