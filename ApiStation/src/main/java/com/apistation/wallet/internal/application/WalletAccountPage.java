package com.apistation.wallet.internal.application;

import java.util.List;

public record WalletAccountPage(
        List<WalletAccountItem> items,
        int page,
        int size,
        long totalElements,
        int totalPages) {

    public WalletAccountPage {
        items = List.copyOf(items);
    }
}
