package com.apistation.identity.internal.domain;

import java.util.List;

public record IdentityInventorySearchResult(
        List<IdentityInventory> items,
        long totalElements,
        long totalPages,
        long availableCount,
        long usedCount) {
}
