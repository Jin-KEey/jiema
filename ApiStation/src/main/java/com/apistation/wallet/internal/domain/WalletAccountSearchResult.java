package com.apistation.wallet.internal.domain;

import java.util.List;

public record WalletAccountSearchResult(
        List<WalletAccount> items,
        long totalElements,
        int totalPages) {

    public WalletAccountSearchResult {
        items = List.copyOf(items);
    }
}
