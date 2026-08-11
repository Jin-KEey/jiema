package com.apistation.identity.internal.domain;

import java.util.List;

public record IdentityPurchaseSearchResult(List<IdentityPurchase> items, long totalElements, long totalPages) {
}
