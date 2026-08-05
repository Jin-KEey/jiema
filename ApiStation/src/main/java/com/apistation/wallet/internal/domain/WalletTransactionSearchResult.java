package com.apistation.wallet.internal.domain;

import java.util.List;

public record WalletTransactionSearchResult(
        List<WalletTransaction> items,
        long totalElements,
        int totalPages) {

    public WalletTransactionSearchResult {
        items = List.copyOf(items);
    }
}
