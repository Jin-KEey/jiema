package com.apistation.identity.internal.application;

import java.util.List;

public record IdentityInventoryPage(List<IdentityInventoryItem> items, int page, int size, long totalElements, long totalPages, long availableCount, long usedCount) { }
