package com.apistation.identity.internal.application;

import java.util.List;

public record IdentityPurchasePage(List<IdentityPurchaseItem> items, int page, int size, long totalElements, long totalPages) { }
